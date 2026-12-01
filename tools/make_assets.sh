#!/usr/bin/env bash
# Bakes the wallpaper's video assets from source/bear.mp4 (needs ffmpeg).
#
#   drift_crossfade.mp4  The clip with its last 0.75 s dissolved into its first 0.75 s,
#                        so the end frame flows straight into the first frame: one
#                        seamless loop that ExoPlayer repeats gaplessly.
#   drift_pingpong.mp4   Forward, then reversed back to the start (endpoints not
#                        doubled), so the loop point is the same frame on both sides.
#   still.jpg            First frame, shown when Battery Saver is on.
#   thumbnail.jpg        Small first frame for the live-wallpaper picker.
#
# Re-encoded at a far lower bitrate than the 25 Mb/s source (less to decode per
# frame = less battery), with a keyframe every 0.5 s so the dive seek is instant.
# Dive times written here must match DIVE_* in Clips.kt.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=source/bear.mp4
OUT=app/src/main/assets
FADE=0.75                       # seconds of dissolve at the loop point
DUR=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$SRC")
ENC=(-an -c:v libx264 -profile:v high -level 4.1 -pix_fmt yuv420p -preset slow -crf 21
     -maxrate 7M -bufsize 14M -g 12 -keyint_min 12 -sc_threshold 0 -bf 0
     -color_range tv -colorspace bt709 -color_trc bt709 -color_primaries bt709
     -movflags +faststart -map_metadata -1)
# Dive targets: crossfade 1.25 s (source 2.0 s minus the 0.75 s trimmed head), ping-pong 2.0 s.
XF_KEYS=(-force_key_frames 1.25)

# Crossfade: body = [FADE, DUR-FADE], tail = [DUR-FADE, DUR] dissolving into head = [0, FADE].
ffmpeg -v error -y -i "$SRC" -filter_complex "
  [0:v]split=3[a][b][c];
  [a]trim=start=$FADE:end=$(echo "$DUR - $FADE" | bc -l),setpts=PTS-STARTPTS[body];
  [b]trim=start=$(echo "$DUR - $FADE" | bc -l),setpts=PTS-STARTPTS[tail];
  [c]trim=end=$FADE,setpts=PTS-STARTPTS[head];
  [tail][head]xfade=transition=fade:duration=$FADE:offset=0[seam];
  [body][seam]concat=n=2:v=1,fps=24,format=yuv420p[v]" -map "[v]" "${ENC[@]}" "${XF_KEYS[@]}" "$OUT/drift_crossfade.mp4"

# Ping-pong: forward frames 0..N-1, then N-2..1 reversed.
ffmpeg -v error -y -i "$SRC" -filter_complex "
  [0:v]split=2[f][r];
  [r]reverse,trim=start_frame=1,setpts=PTS-STARTPTS[rev0];
  [rev0]reverse,trim=start_frame=1,reverse,setpts=PTS-STARTPTS[rev];
  [f][rev]concat=n=2:v=1,fps=24,format=yuv420p[v]" -map "[v]" "${ENC[@]}" "$OUT/drift_pingpong.mp4"

ffmpeg -v error -y -i "$SRC" -frames:v 1 -q:v 3 "$OUT/still.jpg"
ffmpeg -v error -y -i "$SRC" -frames:v 1 -vf scale=360:-2 -q:v 4 app/src/main/res/drawable-nodpi/thumbnail.jpg
ls -l "$OUT" app/src/main/res/drawable-nodpi
