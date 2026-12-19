package cc.slokker.itv.playback

import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsDemuxer
import cc.slokker.itv.media.TsListener
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Usa amostras do demuxer como aproximação às saídas do descodificador. */
class FreezeStreamTest {
    private class Replay : TsListener {
        private val watch = FreezeWatch()
        private val demuxer = TsDemuxer(this)
        private var video = 0L
        private var audio = 0L
        private var pts = -1L
        private var bytes = 0L
        private var now = 0L
        private var tracks = emptyList<TsTrack>()

        override fun onTracks(tracks: List<TsTrack>) { this.tracks = tracks }

        override fun onSample(track: TsTrack, sample: TsSample) {
            when (track.kind) {
                TrackKind.VIDEO -> {
                    video++
                    pts = sample.pts / 90
                }
                TrackKind.AUDIO -> audio++
                else -> Unit
            }
        }

        fun tick(chunk: ByteArray?, buffering: Boolean): Int {
            now += 1000
            if (chunk != null) {
                bytes += chunk.size
                demuxer.feed(chunk, 0, chunk.size)
            }
            return watch.tick(now, video, pts, audio, bytes, video + audio,
                tracks.any { it.kind == TrackKind.VIDEO }, tracks.any { it.kind == TrackKind.AUDIO },
                false, buffering, -1, 6000)
        }

        fun dropTrack(chunk: ByteArray, missing: TrackKind): ByteArray {
            val pid = tracks.single { it.kind == missing }.pid
            val out = java.io.ByteArrayOutputStream()
            for (offset in chunk.indices step 188) {
                val id = ((chunk[offset + 1].toInt() and 31) shl 8) or (chunk[offset + 2].toInt() and 255)
                if (id != pid) out.write(chunk, offset, 188)
            }
            return out.toByteArray()
        }

        fun checkReady() = assertTrue(video > 0 && audio > 0 && pts >= 0)
    }

    private fun replay(missing: TrackKind?, expected: Int, trigger: Int) {
        for (name in listOf("h264_aac.ts", "hevc_ac3.ts", "mpeg2_mp2.ts", "h264_eac3.ts")) {
            val data = javaClass.getResourceAsStream("/ts/$name")!!.use { it.readBytes() }
            val half = data.size / (188 * 2) * 188
            val chunks = listOf(data.copyOfRange(0, half), data.copyOfRange(half, data.size))
            val stream = Replay()
            repeat(16) { assertEquals(FreezeWatch.NONE, stream.tick(chunks[it % 2], false), name) }
            stream.checkReady()
            repeat(12) { assertEquals(FreezeWatch.NONE, stream.tick(null, true), name) }
            val resumed = if (missing == null) chunks else chunks.map { stream.dropTrack(it, missing) }
            repeat(20) {
                val kind = stream.tick(resumed[it % 2], missing == TrackKind.VIDEO)
                assertEquals(if (it == trigger) expected else FreezeWatch.NONE, kind, "$name +${it}s")
            }
        }
    }

    @Test fun audioOnlyAfterGap() = replay(TrackKind.VIDEO, FreezeWatch.VIDEO, 6)
    @Test fun videoOnlyAfterGap() = replay(TrackKind.AUDIO, FreezeWatch.AUDIO, 8)
    @Test fun bothTracksAfterGap() = replay(null, FreezeWatch.NONE, -1)
}
