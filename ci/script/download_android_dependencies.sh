#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "usage: $0 <jvm|full> <destination-directory>" >&2
  exit 2
fi

profile="$1"
destination="$2"
case "$profile" in
  jvm|full) ;;
  *)
    echo "unsupported Android dependency profile: $profile" >&2
    exit 2
    ;;
esac

# Both cache misses and hits use the same archive validation and path policy.
exec python3 -B "$(dirname "$0")/prepare_android_dependencies.py" \
  --profile "$profile" --archives "$destination" --download "${RUNNER_TEMP:?RUNNER_TEMP is required}"
