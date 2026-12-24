"""O essencial de um relatório de falha da Apple (.ips): porque parou, e o que a thread que parou estava a fazer."""
import json
import sys

head, _, body = open(sys.argv[1], encoding="utf-8").read().partition("\n")
report = json.loads(body)
print(json.loads(head).get("os_version"), report.get("cpuType"), report.get("exception"), report.get("termination"))
for key in ("asi", "lastExceptionBacktrace"):
    if key in report:
        print(key, json.dumps(report[key])[:1500])
images = report.get("usedImages", [])
for thread in report.get("threads", []):
    if thread.get("triggered"):
        for frame in thread.get("frames", [])[:40]:
            image = images[frame["imageIndex"]] if frame.get("imageIndex", -1) < len(images) else {}
            print("  ", image.get("name"), frame.get("symbol"), frame.get("symbolLocation"), frame.get("sourceFile", ""), frame.get("sourceLine", ""))
