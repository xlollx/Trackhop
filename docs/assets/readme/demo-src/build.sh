#!/bin/sh
# Rebuild ../demo.gif and ../demo.mp4 from index.html (needs node + playwright + ffmpeg).
set -e
cd "$(dirname "$0")"; T=$(mktemp -d)
NODE_PATH=$(npm root -g) node render.js "$T" 10 36
ffmpeg -v error -y -framerate 10 -i "$T/f%04d.png" -vf "scale=720:405:flags=lanczos,palettegen=max_colors=32:stats_mode=diff" "$T/pal.png"
ffmpeg -v error -y -framerate 10 -i "$T/f%04d.png" -i "$T/pal.png" -lavfi "scale=720:405:flags=lanczos[x];[x][1:v]paletteuse=dither=none:diff_mode=rectangle" -loop 0 ../demo.gif
ffmpeg -v error -y -framerate 10 -i "$T/f%04d.png" -vf "minterpolate=fps=30:mi_mode=blend,format=yuv420p" -c:v libx264 -crf 22 -movflags +faststart ../demo.mp4
# Note: the Desktop/Docker shots (desk-*.jpg) are shown with their top bar cropped (see .D img in index.html)
# because it still carries the old Trackhop logo. Once the server logo is updated, retake the shots and
# remove the crop (margin-top, and set .D height back to 325px).
