import Foundation
import Darwin
import MachO

/// What happened the last time the app closed on its own, for the bug report. Without a Mac there is no other way to
/// read a crash log from the Apple TV.
/// - A crash (a signal: Swift/Kotlin fatal errors, bad memory access…): the stack, the image addresses and the last
///   lines written to stderr (where Swift and Kotlin print the reason) go to a file from the signal handler.
/// - A kill by the system (no signal reaches the app: out of memory): the app was on screen and left no crash, so the
///   next launch says so, with the memory it was using a few seconds before.
enum CrashCapture {
    /// The text of the last unexpected close, kept until a report is sent ([sent]).
    static var lastCrash: String? { UserDefaults.standard.string(forKey: lastKey) }
    /// The last close was unexpected and it is the first launch since (ask to send the report).
    nonisolated(unsafe) private(set) static var crashedLastTime = false

    private static let lastKey = "crash_last"
    private static let onScreenKey = "crash_on_screen"
    private static let memoryKey = "crash_memory_mb"

    // Everything the signal handler touches is set up before: it can't allocate.
    nonisolated(unsafe) private static var fd: Int32 = -1
    nonisolated(unsafe) private static var stderrRead: Int32 = -1
    nonisolated(unsafe) private static var originalStderr: Int32 = -1
    private static let ringSize = 8192
    nonisolated(unsafe) private static var ring = UnsafeMutablePointer<UInt8>.allocate(capacity: ringSize)
    nonisolated(unsafe) private static var ringFill = 0
    nonisolated(unsafe) private static var ringStart = 0
    nonisolated(unsafe) private static var frames = UnsafeMutablePointer<UnsafeMutableRawPointer?>.allocate(capacity: 128)
    nonisolated(unsafe) private static var images = UnsafeMutablePointer<CChar>.allocate(capacity: 1)
    nonisolated(unsafe) private static var imagesLength = 0
    nonisolated(unsafe) private static var scratch = UnsafeMutablePointer<UInt8>.allocate(capacity: 4096)
    private static let signals: [Int32] = [SIGABRT, SIGSEGV, SIGBUS, SIGILL, SIGTRAP, SIGFPE, SIGSYS]

    private static var file: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("last-crash.txt")
    }

    /// At launch, before anything else: reads what the last run left and arms the handlers for this one.
    static func install(version: String) {
        let defaults = UserDefaults.standard
        let previous = (try? String(contentsOf: file, encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let wasOnScreen = defaults.bool(forKey: onScreenKey)
        let memory = defaults.integer(forKey: memoryKey)
        if !previous.isEmpty {
            defaults.set(previous + "\nMemory a few seconds before: \(memory) MB", forKey: lastKey)
            crashedLastTime = true
        } else if wasOnScreen {
            defaults.set("Closed while on screen without a crash: killed by the system (most likely out of memory). " +
                         "Memory a few seconds before: \(memory) MB", forKey: lastKey)
            crashedLastTime = true
        }
        defaults.set(false, forKey: onScreenKey)

        fd = open(file.path, O_WRONLY | O_CREAT | O_TRUNC, 0o644)
        guard fd >= 0 else { return }
        prepareImages(version: version)
        captureStderr()
        for s in signals { signal(s, handler) }
        NSSetUncaughtExceptionHandler { exception in
            let text = "Uncaught exception \(exception.name.rawValue): \(exception.reason ?? "")\n" +
                exception.callStackSymbols.joined(separator: "\n") + "\n"
            CrashCapture.writeText(text)
        }
        Thread.detachNewThread { watchMemory() }
    }

    /// The report with the crash went out: it is not sent again.
    static func sent() {
        UserDefaults.standard.removeObject(forKey: lastKey)
        crashedLastTime = false
    }

    /// On screen (active) or not: a run that ends while on screen without a crash was killed by the system.
    static func onScreen(_ on: Bool) {
        UserDefaults.standard.set(on, forKey: onScreenKey)
    }

    /// The memory the app uses now (what the system counts to kill it), in MB.
    static func memoryMB() -> Int {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
        let result = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        return result == KERN_SUCCESS ? Int(info.phys_footprint >> 20) : -1
    }

    private static func watchMemory() {
        var logged = 0
        while true {
            let mb = memoryMB()
            UserDefaults.standard.set(mb, forKey: memoryKey)
            // In the app log every 100 MB up (the report shows how it grew).
            if mb >= logged + 100 {
                logged = mb - mb % 100
                DebugLog.add("Memory \(mb) MB (\(os_proc_available_memory() >> 20) MB left)")
            }
            Thread.sleep(forTimeInterval: 5)
        }
    }

    /// The app's own images (name, load address, slide): with them the stack addresses can be read later.
    private static func prepareImages(version: String) {
        var text = "GoatTV \(version)\n"
        for i in 0..<_dyld_image_count() {
            guard let name = _dyld_get_image_name(i).map({ String(cString: $0) }), name.contains(".app/"),
                  let header = _dyld_get_image_header(i) else { continue }
            let slide = _dyld_get_image_vmaddr_slide(i)
            text += "Image \((name as NSString).lastPathComponent) at 0x\(String(UInt(bitPattern: header), radix: 16)) slide 0x\(String(slide, radix: 16))\n"
        }
        let bytes = Array(text.utf8CString)
        images = UnsafeMutablePointer<CChar>.allocate(capacity: bytes.count)
        images.initialize(from: bytes, count: bytes.count)
        imagesLength = bytes.count - 1
    }

    /// stderr goes through a pipe: copied to the real stderr and the last [ringSize] bytes kept for the crash file.
    private static func captureStderr() {
        var pipeFds: [Int32] = [0, 0]
        guard pipe(&pipeFds) == 0 else { return }
        originalStderr = dup(STDERR_FILENO)
        dup2(pipeFds[1], STDERR_FILENO)
        close(pipeFds[1])
        stderrRead = pipeFds[0]
        _ = fcntl(stderrRead, F_SETFL, fcntl(stderrRead, F_GETFL) | O_NONBLOCK)
        Thread.detachNewThread {
            var poller = pollfd(fd: stderrRead, events: Int16(POLLIN), revents: 0)
            while true {
                _ = poll(&poller, 1, -1)
                drainStderr()
            }
        }
    }

    /// Reads what is waiting in the stderr pipe into the ring (also from the signal handler: no allocation).
    private static func drainStderr() {
        while true {
            let n = read(stderrRead, scratch, 4096)
            guard n > 0 else { return }
            if originalStderr >= 0 { _ = write(originalStderr, scratch, n) }
            for i in 0..<n {
                ring[(ringStart + ringFill) % ringSize] = scratch[i]
                if ringFill < ringSize { ringFill += 1 } else { ringStart = (ringStart + 1) % ringSize }
            }
        }
    }

    private static func writeText(_ text: String) {
        guard fd >= 0 else { return }
        var copy = text
        copy.withUTF8 { _ = write(fd, $0.baseAddress, $0.count) }
    }

    private static func writeRaw(_ text: StaticString) {
        _ = write(fd, text.utf8Start, text.utf8CodeUnitCount)
    }

    nonisolated(unsafe) private static let handler: @convention(c) (Int32) -> Void = { sig in
        CrashCapture.crashed(sig)
        signal(sig, SIG_DFL)
        raise(sig)
    }

    private static func crashed(_ sig: Int32) {
        guard fd >= 0 else { return }
        writeRaw("Crash: signal ")
        var digits: (UInt8, UInt8) = (UInt8(48 + sig / 10), UInt8(48 + sig % 10))
        withUnsafeBytes(of: &digits) { _ = write(fd, $0.baseAddress, 2) }
        writeRaw("\n")
        _ = write(fd, images, imagesLength)
        let count = backtrace(frames, 128)
        backtrace_symbols_fd(frames, count, fd)
        if stderrRead >= 0 {
            drainStderr()
            writeRaw("--- stderr ---\n")
            let first = min(ringFill, ringSize - ringStart)
            _ = write(fd, ring + ringStart, first)
            if ringFill > first { _ = write(fd, ring, ringFill - first) }
            writeRaw("\n")
        }
        fsync(fd)
    }
}
