#!/usr/bin/env bash
set -euo pipefail

if [[ "$#" -ne 4 ]]; then
  echo "usage: $0 <sanitized-build> <fftools9-overlay> <host-main.c> <new-output-root>" >&2
  exit 2
fi

sanitized_build="$1"
fftools_overlay="$2"
host_main="$3"
output_root="$4"

# The script changes cwd before compiling/running. Reject relative inputs so
# copy and runtime lookup cannot silently resolve against different directories.
for selected_path in "${sanitized_build}" "${fftools_overlay}" "${host_main}" "${output_root}"; do
  if [[ "${selected_path}" != /* ]]; then
    echo "host repro paths must be absolute: ${selected_path}" >&2
    exit 2
  fi
done
build_root="${output_root}/build"
artifacts_root="${output_root}/artifacts"

for required in "${sanitized_build}/Makefile" "${sanitized_build}/ffmpeg" \
                "${fftools_overlay}/ffmpeg.c" "${fftools_overlay}/ffmpegkit_bridge.c" \
                "${host_main}"; do
  if [[ ! -e "${required}" ]]; then
    echo "required host repro input is missing: ${required}" >&2
    exit 2
  fi
done
if [[ -e "${output_root}" ]]; then
  echo "output root already exists: ${output_root}" >&2
  exit 2
fi

mkdir -p "${output_root}"
cp -a --reflink=auto "${sanitized_build}" "${build_root}"
mkdir -p "${artifacts_root}"

# Replace only fftools sources in the isolated copy. The already-built
# sanitizer libraries and fixed OpenH264 dependency stay byte-for-byte equal
# to the qualified host matrix so the variable under test is the r3 bridge.
cp -a "${fftools_overlay}/." "${build_root}/fftools/"
cp "${host_main}" "${build_root}/fftools/ffmpegkit_host_main.c"
# Android compiles these sources from a parent directory where the embedded
# tool tree is named fftools9. Mirror that include root in the isolated host
# build without rewriting the product headers under test.
ln -s fftools "${build_root}/fftools9"

cd "${build_root}"
force_rebuild_args=()
while IFS= read -r -d '' source; do
  relative_source="${source#"${fftools_overlay}/"}"
  force_rebuild_args+=(-W "fftools/${relative_source}")
done < <(find "${fftools_overlay}" -type f -print0)

base_ffmpeg_objects="$(
  make -s --no-print-directory \
    --eval='print-host-objs: ; @printf "%s\n" "$(OBJS-ffmpeg)"' \
    print-host-objs
)"

make -j"$(nproc)" \
  "${force_rebuild_args[@]}" \
  "CFLAGS-ffmpeg=-Wno-error=missing-prototypes" \
  "OBJS-ffmpeg=${base_ffmpeg_objects} fftools/ffmpegkit_bridge.o fftools/ffmpegkit_host_main.o" \
  ffmpeg

sanitizer_env=(
  "ASAN_OPTIONS=abort_on_error=1:detect_leaks=1:halt_on_error=1"
  "UBSAN_OPTIONS=halt_on_error=1:print_stacktrace=1"
)

env "${sanitizer_env[@]}" \
  "${sanitized_build}/ffmpeg" \
    -hide_banner \
    -nostdin \
    -y \
    -f lavfi \
    -i "testsrc2=size=640x360:rate=30" \
    -f lavfi \
    -i "sine=frequency=440:sample_rate=44100" \
    -t 2 \
    -c:v libopenh264 \
    -profile:v constrained_baseline \
    -b:v 1M \
    -c:a aac \
    -b:a 96k \
    -shortest \
    "${artifacts_root}/input.mp4" \
    >"${artifacts_root}/generate.log" 2>&1

run_case() {
  local case_name="$1"
  shift
  env "${sanitizer_env[@]}" \
    "${build_root}/ffmpeg" \
      -hide_banner \
      -nostdin \
      -y \
      -i "${artifacts_root}/input.mp4" \
      "$@" \
      >"${artifacts_root}/${case_name}.log" 2>&1
}

run_case stream-copy \
  -t 1 \
  -c copy \
  "${artifacts_root}/stream-copy.mp4"

run_case audio-extract \
  -vn \
  -c:a aac \
  -b:a 96k \
  "${artifacts_root}/audio-extract.m4a"

run_case video-transcode \
  -vf "scale=320:180" \
  -c:v libopenh264 \
  -profile:v constrained_baseline \
  -b:v 500k \
  -c:a copy \
  "${artifacts_root}/video-transcode.mp4"

for artifact in \
  "${artifacts_root}/input.mp4" \
  "${artifacts_root}/stream-copy.mp4" \
  "${artifacts_root}/audio-extract.m4a" \
  "${artifacts_root}/video-transcode.mp4"; do
  if [[ ! -s "${artifact}" ]]; then
    echo "host repro artifact is empty: ${artifact}" >&2
    exit 1
  fi
done

echo "FFmpegKit r3 host scheduler sanitizer repro: 3/3 PASS"
