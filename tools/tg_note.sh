#!/usr/bin/env bash
# 작업 완료 보고를 관제실 텔레그램 '🤖 작업' 방으로 보낸다. (2026-11-29 사장님)
#   메시지는 stdin 으로 넘겨 quoting·한글·이모지·줄바꿈 걱정 없이 전달.
#   토큰은 맥미니 서버 plist 에서만 읽는다(레포엔 비밀 0). 전송 로직 = server/tg_note.py
#
# 사용:  bash tools/tg_note.sh "<보낼 글>"
#        printf '%s' "<여러 줄 글>" | bash tools/tg_note.sh
set -euo pipefail
HOST="hun@100.86.114.49"
if [ "$#" -ge 1 ]; then
  printf '%s' "$1" | ssh -o ConnectTimeout=20 "$HOST" "python3 ~/ringgo-server/tg_note.py"
else
  ssh -o ConnectTimeout=20 "$HOST" "python3 ~/ringgo-server/tg_note.py"
fi
