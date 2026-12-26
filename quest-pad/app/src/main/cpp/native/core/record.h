/*
 * hakuX native core — recording the game to a video (the in-game menu's
 * Record Video): its clock and its sound. The picture is the presenter's
 * (hw/xbox/hle/vk/swapchain.h), the encoders and the file the app's
 * (record/GameRecorder.kt).
 *
 * The recording's time is the monotonic clock's without the pauses: with a
 * menu open the game stands still, and nothing of it is in the video. The
 * sound is what the device plays, and the player's voice from the microphone,
 * each block by block with the time it was heard at; pulled, both are laid on
 * the recording's time (silence for what is missing, a block left out when it
 * runs ahead), so they can't drift from the picture, and mixed. Pure C (tests/hle/test_record.c).
 */
#ifndef NATIVE_CORE_RECORD_H
#define NATIVE_CORE_RECORD_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define NC_REC_RATE 48000

/* A recording from now on (paused: the game stands still now), and its end.
 * live: a live stream, whose time goes on through the pauses. */
void nc_rec_begin(int64_t now_ns, bool paused, bool live);
void nc_rec_end(void);
bool nc_rec_on(void);
/* The emulation paused or resumed; any time. */
void nc_rec_pause(bool on, int64_t now_ns);
/* A monotonic time as the recording's, in ns; one in a pause: the pause's.
 * *in_pause (may be NULL): whether it was in one, or before the start. */
int64_t nc_rec_time(int64_t mono_ns, bool *in_pause);

/* 48 kHz stereo played at now_ns: the audio callback's, never waits. */
void nc_rec_sound(const int16_t *pcm, unsigned frames, int64_t now_ns);
/* What of the microphone's goes in. gate: NC_REC_GATE_OFF, all of it;
 * NC_REC_GATE_AUTO, while someone speaks (loudspeaker: the game is heard from
 * one, by the microphone too: it is told from a voice by how loud it comes
 * back); under 0, what is at least that many dB (0 dB: the loudest there is). */
enum { NC_REC_GATE_OFF, NC_REC_GATE_AUTO };
void nc_rec_voice_when(int gate, bool loudspeaker);
/* Shut, the gate waits so long, and then takes so long, to be so many dB down
 * (0: silent). As it is: 400, 100, 0. */
void nc_rec_gate_shape(int hold_ms, int fade_ms, float down_db);
/* How loud the room and the voice have been lately, in dB before the
 * percent; false: nothing heard yet. */
bool nc_rec_voice_levels(float *room, float *voice);
/* 48 kHz mono whose first frame the microphone heard at at_ns, this many
 * percent as loud; heard: how loud it is for the gate (denoise.h's), under 0: as
 * loud as it is. One caller at a time. */
void nc_rec_voice(const int16_t *pcm, unsigned frames, int percent, int64_t at_ns, float heard);
/* The recording's next frames, stereo, up to max and as far as its time is
 * at now_ns, less the while blocks take to come (last: all of it): how many.
 * game: the game's sound in it. One caller at a time. */
unsigned nc_rec_pull(int16_t *out, unsigned max, bool game, bool last, int64_t now_ns);

#ifdef __cplusplus
}
#endif

#endif
