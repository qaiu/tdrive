#!/bin/bash
set -eu
ffmpeg -y -hide_banner -loglevel error -f lavfi -i 'testsrc2=size=320x180:rate=24:duration=20' \
 -f lavfi -i 'sine=frequency=440:sample_rate=48000:duration=20' \
 -map 0:v -map 1:a -map 1:a -map 1:a -map 1:a -c:v libx265 -preset ultrafast -x265-params 'pools=2:log-level=error' \
 -c:a:0 dca -ac:a:0 6 -c:a:1 eac3 -ac:a:1 6 -c:a:2 truehd -ac:a:2 6 -c:a:3 aac -ac:a:3 2 -strict -2 \
 -metadata:s:a:0 language=chi -metadata:s:a:1 language=eng -metadata:s:a:2 language=jpn "$TEST_MKV"
go test -v -tags desktop,production,webkit2_41 -run TestMpvTracks .
