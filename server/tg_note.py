#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""작업 완료 보고를 관제실 텔레그램 '🤖 작업' 방으로 보낸다. (2026-11-29 사장님)

- 토큰은 **서버 plist(EnvironmentVariables)에서 읽는다** → 레포엔 비밀값 0 (§6).
- 첫 실행이면 '🤖 작업' 포럼 토픽을 만들어 thread_id 를 ~/.ringgo_tg_dev_topic 에 저장.
  (봇이 그룹 관리자 + 토픽관리 권한이 있어야 생성됨. 실패하면 사장님이 방을 만들고
   그 thread_id 를 그 파일에 한 줄로 넣어주면 된다.)
- 메시지는 argv[1] 또는 **stdin** 으로 받는다(긴 글·한글·이모지·줄바꿈 안전).

사용:  printf '%s' "<보낼 글>" | python3 tg_note.py
       python3 tg_note.py "<보낼 글>"
"""
import json
import os
import plistlib
import sys
import urllib.request

PLIST = os.path.expanduser("~/Library/LaunchAgents/com.detailline.ringgo-server.plist")
TOPIC_FILE = os.path.expanduser("~/.ringgo_tg_dev_topic")
TOPIC_NAME = "🤖 작업"


def _env():
    with open(PLIST, "rb") as f:
        p = plistlib.load(f)
    e = p.get("EnvironmentVariables", {})
    return e.get("TELEGRAM_BOT_TOKEN", ""), e.get("TELEGRAM_GROUP_CHAT_ID", "")


def _api(tok, method, payload):
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        "https://api.telegram.org/bot%s/%s" % (tok, method),
        data=data,
        headers={"Content-Type": "application/json; charset=utf-8"},
    )
    return json.load(urllib.request.urlopen(req, timeout=10))


def _ensure_topic(tok, chat):
    if os.path.exists(TOPIC_FILE):
        v = open(TOPIC_FILE).read().strip()
        if v:
            return v
    r = _api(tok, "createForumTopic", {"chat_id": chat, "name": TOPIC_NAME})
    if not r.get("ok"):
        raise SystemExit("createForumTopic FAIL: %s" % str(r)[:300])
    tid = str(r["result"]["message_thread_id"])
    open(TOPIC_FILE, "w").write(tid)
    return tid


def main():
    msg = sys.argv[1] if len(sys.argv) > 1 else sys.stdin.read()
    msg = (msg or "").strip()
    if not msg:
        raise SystemExit("빈 메시지")
    tok, chat = _env()
    if not tok or not chat:
        raise SystemExit("plist 에 TELEGRAM_BOT_TOKEN / TELEGRAM_GROUP_CHAT_ID 없음")
    tid = _ensure_topic(tok, chat)
    r = _api(tok, "sendMessage", {
        "chat_id": chat, "message_thread_id": int(tid), "text": msg,
    })
    if r.get("ok"):
        print("OK thread=%s" % tid)
    else:
        raise SystemExit("sendMessage FAIL: %s" % str(r)[:300])


if __name__ == "__main__":
    main()
