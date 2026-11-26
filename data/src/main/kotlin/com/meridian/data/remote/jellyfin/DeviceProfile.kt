package com.meridian.data.remote.jellyfin

import android.media.MediaCodecList
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The decoder MIME types this device offers. */
fun interface CodecSupport {
    fun decoderMimeTypes(): Set<String>
}

@Singleton
class AndroidCodecSupport @Inject constructor() : CodecSupport {
    private val cached: Set<String> by lazy {
        try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filterNot { it.isEncoder }
                .flatMapTo(HashSet()) { info -> info.supportedTypes.map { it.lowercase() } }
        } catch (_: Exception) {
            emptySet()
        }
    }

    override fun decoderMimeTypes(): Set<String> = cached
}

/**
 * Describes to Jellyfin what this device can play.
 *
 * The server uses it to decide between direct play and transcoding, so it only lists codecs the
 * device actually has decoders for. Anything else is transcoded by the server up front instead
 * of failing during playback.
 */
object DeviceProfileFactory {
    const val DIRECT_PLAY_BITRATE = 120_000_000
    const val CODEC_FALLBACK_BITRATE = 20_000_000
    const val STALL_FALLBACK_BITRATE = 8_000_000

    private const val CONTAINERS = "mkv,mp4,m4v,mov,webm,ts,mpegts,avi,flv,mpeg,mpg"

    private val videoCodecs = listOf(
        "h264" to "video/avc",
        "hevc" to "video/hevc",
        "vp9" to "video/x-vnd.on2.vp9",
        "av1" to "video/av01",
        "vp8" to "video/x-vnd.on2.vp8",
        "mpeg2video" to "video/mpeg2",
        "mpeg4" to "video/mp4v-es",
        "vc1" to "video/wvc1",
    )

    private val audioCodecs = listOf(
        "aac" to "audio/mp4a-latm",
        "mp3" to "audio/mpeg",
        "ac3" to "audio/ac3",
        "eac3" to "audio/eac3",
        "flac" to "audio/flac",
        "opus" to "audio/opus",
        "vorbis" to "audio/vorbis",
        "dts" to "audio/vnd.dts",
        "truehd" to "audio/true-hd",
    )

    /** Decoders every Android TV device ships, listed even if the codec query reports nothing. */
    private val always = setOf("video/avc", "audio/mp4a-latm", "audio/mpeg")

    /** What to assume when the device's codec list cannot be read at all. */
    private val baseline = always + setOf("audio/opus", "audio/vorbis", "audio/flac")

    private val textSubtitles = listOf("srt", "subrip", "vtt", "webvtt", "ass", "ssa")
    private val embeddedSubtitles = listOf(
        "srt", "subrip", "ass", "ssa", "vtt", "webvtt", "mov_text", "ttml", "pgssub", "pgs", "dvdsub", "dvbsub",
    )

    fun supportedVideoCodecs(decoders: Set<String>): List<String> = supported(videoCodecs, decoders)

    fun supportedAudioCodecs(decoders: Set<String>): List<String> = supported(audioCodecs, decoders) + "pcm_s16le"

    private fun supported(codecs: List<Pair<String, String>>, decoders: Set<String>): List<String> {
        val available = always + decoders.ifEmpty { baseline }
        return codecs.filter { (_, mime) -> mime in available }.map { it.first }
    }

    fun build(decoders: Set<String>, maxBitrate: Int): JsonObject {
        val video = supportedVideoCodecs(decoders).joinToString(",")
        val audio = supportedAudioCodecs(decoders).joinToString(",")
        val transcodeAudio = listOf("aac", "mp3", "ac3").filter { it in audio.split(',') }.joinToString(",")

        return buildJsonObject {
            put("Name", "${JellyfinAuth.CLIENT_NAME} (Media3)")
            put("MaxStreamingBitrate", maxBitrate)
            put("MaxStaticBitrate", maxBitrate)
            put("MusicStreamingTranscodingBitrate", 192_000)
            putJsonArray("DirectPlayProfiles") {
                addJsonObject {
                    put("Type", "Video")
                    put("Container", CONTAINERS)
                    put("VideoCodec", video)
                    put("AudioCodec", audio)
                }
            }
            putJsonArray("TranscodingProfiles") {
                addJsonObject {
                    put("Type", "Video")
                    put("Container", "ts")
                    put("Protocol", "hls")
                    put("Context", "Streaming")
                    put("VideoCodec", "h264")
                    put("AudioCodec", transcodeAudio)
                    put("MaxAudioChannels", "6")
                    put("MinSegments", 1)
                    put("BreakOnNonKeyFrames", true)
                }
            }
            putJsonArray("ContainerProfiles") {}
            putJsonArray("CodecProfiles") {
                // 10-bit H.264 has essentially no hardware decoder support on TV chipsets.
                addJsonObject {
                    put("Type", "Video")
                    put("Codec", "h264")
                    putJsonArray("Conditions") {
                        condition("LessThanEqual", "VideoBitDepth", "8")
                        condition("LessThanEqual", "VideoLevel", "52")
                    }
                }
            }
            putJsonArray("SubtitleProfiles") {
                for (format in textSubtitles) subtitle(format, "External")
                for (format in embeddedSubtitles) subtitle(format, "Embed")
            }
        }
    }

    private fun JsonArrayBuilder.condition(condition: String, property: String, value: String) {
        addJsonObject {
            put("Condition", condition)
            put("Property", property)
            put("Value", value)
            put("IsRequired", false)
        }
    }

    private fun JsonArrayBuilder.subtitle(format: String, method: String) {
        addJsonObject {
            put("Format", format)
            put("Method", method)
        }
    }
}
