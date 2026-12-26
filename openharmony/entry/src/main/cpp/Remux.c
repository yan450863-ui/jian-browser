#include <stdint.h>
#include <stdbool.h>
#include <string.h>
#include <sys/stat.h>
#include <multimedia/player_framework/native_avdemuxer.h>
#include <multimedia/player_framework/native_avmuxer.h>

// A continuous MPEG-TS download with one AVC track and, optionally, one AAC track.
// Keep only the next compressed packet per track, even for large downloads.
typedef struct {
    OH_AVFormat *format;
    OH_AVBuffer *packet;
    int32_t output;
    int64_t dts;
    OH_AVCodecBufferAttr attr;
    bool started;
    bool ended;
} Track;

static bool ReadPacket(OH_AVDemuxer *reader, uint32_t index, Track *track)
{
    if (OH_AVDemuxer_ReadSampleBuffer(reader, index, track->packet) != AV_ERR_OK ||
        OH_AVBuffer_GetBufferAttr(track->packet, &track->attr) != AV_ERR_OK) {
        return false;
    }
    if (track->attr.flags & AVCODEC_BUFFER_FLAGS_EOS) {
        track->ended = true;
        return track->started;
    }
    if (track->attr.size <= 0 || (track->attr.flags & AVCODEC_BUFFER_FLAGS_INCOMPLETE_FRAME)) {
        return false;
    }
    OH_AVFormat *meta = OH_AVBuffer_GetParameter(track->packet);
    if (!meta) {
        return false;
    }
    int64_t dts = track->attr.pts;
    OH_AVFormat_GetLongValue(meta, OH_MD_KEY_DECODING_TIMESTAMP, &dts);
    OH_AVFormat_Destroy(meta);
    // Reject discontinuities and sentinel timestamps. PTS may move backwards with B-frames.
    if ((track->started && dts < track->dts) || dts < INT64_MIN / 2 || dts > INT64_MAX / 2 ||
        track->attr.pts < INT64_MIN / 2 || track->attr.pts > INT64_MAX / 2) {
        return false;
    }
    track->dts = dts;
    track->started = true;
    return true;
}

static bool CopyPackets(OH_AVDemuxer *reader, OH_AVMuxer *writer, Track *tracks, int count)
{
    int64_t origin = INT64_MAX;
    for (int i = 0; i < count; ++i) {
        if (!ReadPacket(reader, i, &tracks[i])) {
            return false;
        }
        if (tracks[i].attr.pts < origin) {
            origin = tracks[i].attr.pts;
        }
    }
    for (;;) {
        int index = -1;
        for (int i = 0; i < count; ++i) {
            if (!tracks[i].ended && (index < 0 || tracks[i].dts < tracks[index].dts)) {
                index = i;
            }
        }
        if (index < 0) {
            return true;
        }
        // Use one timeline for both tracks to preserve the original A/V offset.
        Track *track = &tracks[index];
        OH_AVFormat *meta = OH_AVBuffer_GetParameter(track->packet);
        if (!meta) {
            return false;
        }
        bool updated = OH_AVFormat_SetLongValue(meta, OH_MD_KEY_DECODING_TIMESTAMP, track->dts - origin) &&
            OH_AVBuffer_SetParameter(track->packet, meta) == AV_ERR_OK;
        OH_AVFormat_Destroy(meta);
        track->attr.pts -= origin;
        if (!updated || OH_AVBuffer_SetBufferAttr(track->packet, &track->attr) != AV_ERR_OK ||
            OH_AVMuxer_WriteSampleBuffer(writer, track->output, track->packet) != AV_ERR_OK ||
            !ReadPacket(reader, index, track)) {
            return false;
        }
    }
}

bool RemuxToMp4(int input, int output)
{
    struct stat file;
    if (fstat(input, &file) != 0 || file.st_size <= 0 || file.st_size % 188 != 0) {
        return false;
    }
    OH_AVSource *source = OH_AVSource_CreateWithFD(input, 0, file.st_size);
    if (!source) {
        return false;
    }
    OH_AVFormat *info = OH_AVSource_GetSourceFormat(source);
    OH_AVDemuxer *reader = NULL;
    OH_AVMuxer *writer = NULL;
    Track tracks[2] = {0};
    int32_t count = 0;
    bool video = false;
    bool audio = false;
    bool success = false;
    if (!info || !OH_AVFormat_GetIntValue(info, OH_MD_KEY_TRACK_COUNT, &count) || count < 1 || count > 2) {
        goto cleanup;
    }
    reader = OH_AVDemuxer_CreateWithSource(source);
    writer = OH_AVMuxer_Create(output, AV_OUTPUT_FORMAT_MPEG_4);
    if (!reader || !writer) {
        goto cleanup;
    }
    for (int i = 0; i < count; ++i) {
        Track *track = &tracks[i];
        track->format = OH_AVSource_GetTrackFormat(source, i);
        const char *mime = NULL;
        if (!track->format || !OH_AVFormat_GetStringValue(track->format, OH_MD_KEY_CODEC_MIME, &mime) || !mime) {
            goto cleanup;
        }
        if (!video && strcmp(mime, OH_AVCODEC_MIMETYPE_VIDEO_AVC) == 0) {
            video = true;
            track->packet = OH_AVBuffer_Create(8 * 1024 * 1024);
        } else if (!audio && strcmp(mime, OH_AVCODEC_MIMETYPE_AUDIO_AAC) == 0) {
            audio = true;
            track->packet = OH_AVBuffer_Create(64 * 1024);
        } else {
            goto cleanup; // Never silently drop an unsupported or additional track.
        }
        if (!track->packet || OH_AVDemuxer_SelectTrackByID(reader, i) != AV_ERR_OK ||
            OH_AVMuxer_AddTrack(writer, &track->output, track->format) != AV_ERR_OK) {
            goto cleanup;
        }
    }
    if (video && OH_AVMuxer_Start(writer) == AV_ERR_OK) {
        bool copied = CopyPackets(reader, writer, tracks, count);
        success = OH_AVMuxer_Stop(writer) == AV_ERR_OK && copied;
    }

cleanup:
    if (writer) { OH_AVMuxer_Destroy(writer); }
    if (reader) { OH_AVDemuxer_Destroy(reader); }
    for (int i = 0; i < 2; ++i) {
        if (tracks[i].packet) { OH_AVBuffer_Destroy(tracks[i].packet); }
        if (tracks[i].format) { OH_AVFormat_Destroy(tracks[i].format); }
    }
    if (info) { OH_AVFormat_Destroy(info); }
    OH_AVSource_Destroy(source);
    return success;
}
