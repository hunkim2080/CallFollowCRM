# RING-GO monorepo — Claude 작업 룰

이 repo 는 RING-GO 앱(`app/`) + 서버(`server/`) 가 같이 있는 monorepo 입니다.
어떤 종류의 Claude (Code / Cowork) 든 이 repo 에서 일할 때 반드시 이 룰을 따른다.

> 📍 **이 파일 다음으로 `docs/GOTCHAS.md` 를 읽는다.**
> 여기 적힌 건 「어떻게 일하나(룰)」이고, 거기 적힌 건 **「여기서 실제로 터진 자리」**다
> (업무폰은 읽기 전용 · 빌드는 PowerShell · 라이브 서버는 git 아님 · 한글 cp949 착시).
> 그 지식이 2026-10-02 까지 **데스크탑 한 대의 개인 메모에만** 있어서 다른 머신 Claude 가 같은 사고를 쳤다.

---

## 0. 최우선 룰 — 프로토타입 = 실전 스펙 (그대로 옮긴다, 멋대로 X)

### 📍 출처는 **`docs/PROTOTYPES.md` 한 군데**다

사장님이 **실전에 쓰려고 직접 만든 프로토 = 곧 제품**이다. **화면을 만들기 전 `docs/PROTOTYPES.md`
에서 그 화면을 찾아 열어보고** 1:1 로 옮긴다. **표에 없으면 지어내지 말고 사장님께 묻는다.**

> ⚠️ 2026-10-02 까지 이 자리엔 `design-preview/ringgo-redesign.html` **한 파일만** 적혀 있었다.
> 그런데 그 파일은 **2026-09-21 이후 안 바뀌었고**, 실제 스펙은 사장님이 보시는 **아티팩트 프로토**로
> 옮겨갔다 — **제일 중요한 룰이 옛 주소를 가리키고** 있었다. 그 html 은 이제 **「옛것」**이다.
> AI 는 출처가 없으면 **빈칸을 상상으로 채운다.** 사장님 의도와 다른 게 나오는 뿌리가 바로 이것이다.
>
> 🔁 **새 프로토를 만들면 `docs/PROTOTYPES.md` 에 한 줄 추가한다** — 안 적으면
> 다음 사람이 그 화면을 상상으로 만든다. (빌드가 그 문서를 지킨다 — §12-G ⑤)

**찾은 프로토를 100% 그대로 옮긴다. 다음을 전부 포함한다:**
- **모든 글/카피** — 제목·버튼·안내문·placeholder·빈 화면 문구·토스트·에러까지 **글자 그대로(verbatim)**.
- **모든 양식/폼** — 폼 필드 종류·순서·문구 그대로. 프로토에 없는 입력칸 추가 금지.
- **모든 배치/레이아웃** — 화면 안 **섹션 순서·위치, 배너·카드·칩·버튼의 위치와 순서**까지 그대로. 빼거나 더하거나 자리 바꾸지 않는다.
- **모든 디자인 값** — 색·간격(px→dp)·둥글기·그림자·폰트 굵기·자간 그대로.
  ⚠️ 단 **색은 hex 를 그대로 박지 않는다** — `Color(0xFF…)` 는 새 파일에서 `style_guard` 가 **빌드로 막는다**.
  프로토의 hex 에 해당하는 **`AppTheme.colors.*` 토큰**을 쓴다(없으면 토큰을 먼저 만든다).
  "그대로"가 뜻하는 건 **눈에 보이는 결과가 같은 것**이고, 적는 방법은 토큰이다.
- **모든 흐름** — 화면 전환·단계 순서 그대로.

- ❌ **금지:** 프로토를 "추상적 설명/요약"만 보고 Claude 판단으로 내용·위치·구성을 새로 짜거나 바꾸거나 "개선"하기.
  (실제 사고: 접수서에 프로토에 없는 "평수·시공 부위 입력" 칸 추가. 홈에 프로토에 없는 필터칩 유지·섹션 순서 다름.)
- ✅ **필수:** 화면 만들기 전, `docs/PROTOTYPES.md` 에서 그 화면의 프로토를 찾아 **열어서 실제 내용
  (문구·필드·배치·값)을 직접 읽고** 1:1 로 옮긴다. 「그런 화면이었던 것 같다」로 만들지 않는다.
- ❓ **프로토에 없거나 모호하면 → 지어내지 말고 사장님께 묻는다** (§8 · §10).
  프로토 자체가 **없는 화면**이면 먼저 프로토를 만들어 보여드리고 「가」를 받는다 — 코드부터 쓰지 않는다.
- 핸드오프/SYNC 에 기능 적을 때도 "추상 요약" 말고 **프로토의 해당 함수/화면 id 를 지목**한다.
  (예: "접수서 = 프로토 `openQuote` 그대로" — 설명이 아니라 출처를 가리킨다)

### 🧩 단, 「기본 UX」는 프로토에 없어도 챙긴다 — 묻지 않는다 (2026-10-26 사장님 지시)

프로토는 보통 **한 장짜리 목업**이라 "여러 장 넘기기 · 핀치줌 · 취소 · 되돌리기 · 연타 막기 · 빈 화면 ·
**도구바 고정**" 같은 **모든 앱이 당연히 갖춘 동작**을 다 못 담는다. 이걸 빼먹으면 "프로토대로 했다"지만 **엉성한 앱**이 된다.

- ✅ **기본 UX = 플랫폼 표준.** 남들(삼성 갤러리·토스 등)이 **다 그렇게 하는 동작**은 프로토에 안 그려져 있어도 **그대로 적용한다.** 이건 「멋대로 개선」이 아니다.
- ⚖️ **가르는 잣대 하나:**
  - **글·필드·배치·구성·색** = 프로토 그대로 (← 여긴 지어내기·개선 **금지**, §0 본문)
  - **동작의 관습(어떻게 움직이나)** = 플랫폼 표준대로 (← 여긴 묻지 말고 **챙김**)
- 실제(2026-10-26): 사진 크게보기에서 **회전 도구바가 사진마다 붙어** 옆으로 넘길 때 같이 밀렸다 → 갤러리처럼 **바닥에 고정**이 기본 UX. 프로토엔 여러 장 넘김이 없어 안 보였던 틈.
- 애매하면(이게 표준인지 취향인지 모르겠으면) 그때만 §8·§10 으로 묻는다.
- 체크리스트(핀치줌·취소·되돌리기·연타막기·빈화면 …)는 메모리 `feedback_check_basic_ux_unprompted` 참고.

> 이유: 사장님이 프로토를 매우 공들여 만들었고, 그게 곧 제품이다. Claude 의 "비슷하게 / 개선해서 / 더 나을 것 같아서" 는 전부 스펙 위반이다.
> **그러나 「기본 UX」는 그 반대가 아니다** — 프로토에 없다고 **빼먹는 것**도 똑같이 스펙 위반이다(엉성한 앱이 나온다).

---

## 1. 작업 분담

| 폴더 | 누가 만지나 | 머신 |
|---|---|---|
| `app/` (안드로이드, Kotlin) | 컴퓨터 1 데스크탑의 Claude Code | 사장님 데스크탑 |
| `server/` (FastAPI, Python) | Mac mini 의 Cowork (또는 Claude Code) | Mac mini |
| `docs/SYNC.md` | 양쪽이 공유 (작업 시작/종료 시 필수) | (git 으로 sync) |
| `pricing.md`, `*.md` 사양서 | 사장님이 정함, 양쪽은 참고만 | (git 으로 sync) |

**기본은 영역 침범 금지** — 안드로이드 Claude 는 `server/` 안 만짐. 서버 Claude 는 `app/` 안 만짐.

### ⚠️ 예외 — 서버 담당이 없을 때 (2026-10-02 현실 반영)
맥미니 Cowork 의 마지막 작업은 **2026-09-24** 이고, 그 뒤 서버 수정은 **전부 안드로이드 쪽이 했다(43건)**.
그래서 「서버 안 만짐」만 적어두면 **§13②(막는 건 서버가 최종 결정권자)를 지킬 수가 없다.**

- 서버 담당이 응답하지 않거나 2회 이상 실패하면 **안드로이드 Claude 가 직접 고친다.**
- 단 **반드시 `docs/GOTCHAS.md` §3 의 절차**로 (라이브는 git 이 아니다 — 통짜 배포 금물).
- 고친 사람이 **`smoke.sh` 10개 통과까지 본인이 확인**하고, 같은 변경을 **repo 쪽에도 push** 한다.
- `docs/SYNC.md` 블록 머리에 `android (+ server)` 로 적어 **누가 만졌는지 남긴다.**

---

## 2. 모든 Claude 의 필수 워크플로우

### 작업 시작 전 (예외 없음)
```bash
# 맥미니:  cd ~/paperclip-company/workspaces/CallFollowCRM
# 데스크탑: cd /d/dev/CallFollowCRM        ← 안드로이드 담당은 여기다
git pull --rebase
tail -100 docs/SYNC.md   # 다른 쪽이 뭐 했나 확인
```

### 작업 끝낸 후 (예외 없음)
1. `docs/SYNC.md` 끝에 한 블록 append:
   ```
   ## YYYY-MM-DD HH:MM · [server|android|cowork]
   <한 줄 요약>
   - 변경: <영향 받는 다른 쪽 인터페이스 / API / UI / 데이터 모델>
   - 폰 확인: <무엇을 어느 폰에서 눈으로 봤나 / 못 봤으면 "못 봄">
   - 다음 액션 (있으면): <상대편이 해야 할 일>
   ```
   ⚠️ **`commit: <hash>` 는 적지 않는다** — SYNC 를 쓴 뒤에 커밋하니 **그 시점엔 해시를 모른다.**
   (그래서 최근 40블록 중 4개만 해시가 있었다 = 지킬 수 없는 룰이었다. 2026-10-02 Fable 점검)
   찾아야 할 땐 커밋 **제목**으로 찾는다 — 제목은 요약과 같게 쓴다.
2. 🩺 **`gradlew health`** — 숫자를 재서 `docs/HEALTH.md` 에 한 줄 쌓고, **그 숫자를 보고에 적는다.**
   (2026-10-02: 제가 「2,000줄 넘는 파일 8 → 7개」 라고 적었는데 틀렸다 — 계기판이 바로 잡았다.
    "괜찮습니다" 는 검사할 수 없고, 숫자는 검사할 수 있다)
3. `git add . && git commit -m "<요약>" && git push`
   🚀 **내부배포(Play 내부테스트)는 수정할 때마다 자동으로 올린다** (2026-11-01 사장님 "내부배포는 항상 수정하면 자동으로 올려"):
   push 뒤 `git tag "upload-$(date +%Y%m%d-%H%M)" <HEAD> && git push origin <tag>` → `upload-*` 태그가 트리거다
   (**브랜치 push 아님** — 검증 안 된 빌드가 베타에 뜬 사고로 일부러 뺌, §7·`play-deploy.yml`. 워크플로를 브랜치 트리거로 바꾸지 말 것).
   여러 커밋이면 **마지막에 한 번만** 태그. 올린 뒤 Actions 완료까지 지켜보고 성공/실패 보고. 묻지 않는다.
   ⚠️ 단 **정식 출시 · 서버 라이브 · 사이트** 배포는 **여전히 사장님이 시킬 때만** — 묻고 기다린다.

---

## 3. 사양서 위치

- `RINGGO_BACKEND_BRIEF.md` — 서버 API 전체 요약
- `RINGGO_SERVER_SPEC.md` — 서버 기능 명세
- `RINGGO_SERVER_PHASE1_UPGRADE.md` — Phase 1 (Claude Sonnet 도입)
- `RINGGO_SERVER_P0P1P2_UPGRADE.md` — §11/§12/§13 등 우선순위별 작업
- `ROADMAP.md` — 전체 로드맵
- `NEXT_SESSION_TODO.md` — 다음에 할 일

---

## 4. 현재 서버 상태 (직전 cowork 작업 기준)

- 모델: `claude-sonnet-4-6` (사장님 다운그레이드 X)
- 단가 dict (`MODEL_PRICING_USD_PER_M`): sonnet / opus / haiku 다 박힘 → 추후 모델 전환 시 비용 계산 자동
- DB: SQLite `cache.db` (suggestions_cache / api_usage / summary_cache / llm_usage_log)
- 운영: launchd `com.detailline.ringgo-server`, port 8000, 0.0.0.0
- 네트워크: Tailnet IP 100.86.114.49
- 대시보드: **`https://api.si0in.kr/admin`** (HTML, 모바일 친화)
  — 사장님이 여는 주소. `100.86.114.49:8000` 은 **같은 서버의 다른 문**(Tailnet 전용)이다
- 자동 보고: Gmail "RING-GO" 라벨 (Label_2) 자동 부착, Zapier MCP `gmail/message` 액션

---

## 5. 자동 보고 메일 (Cowork 만 — Claude Code 는 안 함)

RING-GO 관련 작업이 끝난 시점에 Cowork 는 자동으로 hugman2080@gmail.com 으로 작업 완료 보고 메일 발송.

- 도구: Zapier MCP — `mcp__9a569859-40c2-4e1e-94bd-1873c991cc6d__execute_zapier_write_action`
- app: `gmail`, action: `message`
- 수신: `hugman2080@gmail.com`
- 라벨: `Label_2` (RING-GO)
- 전문 룰 + 본문 템플릿: `docs/AUTO_REPORT_RULE.md`

---

## 6. 보안

- `com.detailline.ringgo-server.plist` 는 절대 git 에 안 올라감 (`.gitignore` 등록됨, CLAUDE_API_KEY 환경변수 박혀있음)
- `cache.db`, `*.log`, `venv/`, `__pycache__/` 도 `.gitignore`
- GitHub PAT 는 git remote URL 에 평문으로 박혀있으면 안 됨 (Keychain 또는 gh CLI 권장)

---

## 7. 검증 / 배포

- 🚨 **`server/deploy_phase1.sh` 를 함부로 돌리지 않는다.**
  이 스크립트는 repo 의 `main.py` 를 **통째로** 라이브에 복사한다. 그런데 라이브는 **git 이 아니고
  origin 보다 ~193커밋 뒤**에 있다 → 돌리면 **미배포분이 한꺼번에 나간다.**
  (예전엔 이 줄에 "사장님이 보통 한 줄로 `bash server/deploy_phase1.sh`" 라고 적혀 있었다 —
   금지된 행동을 기본 행동으로 적어둔 셈이었다. 2026-10-02 Fable 점검에서 삭제)
- ✅ **한 군데만 고치는 안전한 절차 → `docs/GOTCHAS.md` §3** (scp → 패치 → py_compile → 백업 → 교체 → kickstart → smoke)
- 검증: **`bash server/smoke.sh` (10개)** — 배포 뒤 **반드시**. `/health` 는 무슨 일이 나도 200 이라 믿을 수 없다
- `server/test_section12.sh` 도 있음 (`test_p0p1p2.sh` 는 **없어졌다**)

---

## 8. 의문점 발생 시

- 작업 도중 의문 생기면 **즉시 사장님께 묻기** (마음대로 추측 X)
- 양쪽 Claude 사이 spec 충돌 의심되면 `docs/SYNC.md` 에 "의문" 블록 append 후 사장님 알림

## 9. 사장님께 설명하는 방식 (2026-07-02 사장님 지시)

- 복잡한 기술 내용(버그 원인, 서버 구조, 결정 필요 사안)을 사장님께 설명할 때는
  **초등학생도 이해할 수 있게 비유로 풀어서** 설명한다.
- 예시 (invite 403 설명): "협업 공유 문은 경비원 2명이 지킴. 경비원 B(유료 검사)한테
  '베타 기간이니 쉬어'라는 쪽지를 붙여놨는데, 서버 재시작 때 쪽지가 떨어져서
  B가 다시 일어나 막은 것. → 쪽지 대신 B의 머릿속 규칙 자체를 바꿈."
- 기술 용어·코드 얘기를 먼저 쏟지 말고, 비유 설명 먼저 → 필요하면 기술 상세는 뒤에.
- 특히 **사장님이 판단/결정해야 하는 사안**은 반드시 이 방식으로.

## 10. ⭐ 만들기 전에 "왜"부터 — 의도 파악 필수 (2026-07-29 사장님 지시)

**사장님이 그냥 "이거 해줘" 라고 시켜도, 바로 만들지 말고 항상 "왜 그렇게 하고 싶은지(의도)"를 먼저 묻고 파악한 뒤 개발한다.**

- 이유: Claude 가 의도를 안 물어보고 그냥 만들면 **사장님 의도와 다른 방향으로 만드는 경우가 많았다** (사장님 직접 지적, 2026-07-29).
- "어떻게 만들지(HOW)" 로 바로 들어가지 말고, **"왜(WHY)·무엇을 위해서" 를 먼저 확인**한다. 의도를 알면 사장님이 말한 방법보다 **더 나은 해법**이 나올 수 있다 (사장님이 지시한 구현 = 그가 떠올린 한 가지 방법일 뿐, 목표 자체가 아님).
- 방법: 지시를 받으면 → 짐작되는 의도 몇 개를 제시하며 **"이거 왜 하고 싶으세요? 목표가 뭐예요?"** 를 묻는다 → 진짜 의도를 듣고 → 그 의도에 맞춰 설계·개발 → (필요시 더 나은 대안 추천).
- 실제 사례: "베타 신청 30분/1시간 뒤 자동승인" 지시 → 진짜 의도 = ①**사장님이 신청자를 직접 보고 선별하고 싶어서** ②**고객에게 앱 가치를 높이려고(아무나 즉시 X, 선별된 베타)**. 이 의도를 알아야 "타이머만 다는" 게 아니라 "선별 검토 + 프리미엄 대기 UX" 로 제대로 설계된다.
- §8(의문점 발생 시 묻기)의 강화판: 의문이 없어 보여도, **명령의 의도는 항상 확인**한다.

## 11. 🔎 3회 삽질하면 → GitHub/레퍼런스 싹 뒤지기 (2026-08-31 사장님 지시)

**같은 문제를 3번 이상 시도했는데 못 풀면(= 삽질 중이면), 계속 추측·재시도하지 말고 즉시 "남들은 어떻게 했나"를 조사한다.**

- 조사 대상: **GitHub 오픈소스 코드**(비슷한 구현·이슈·PR) + 웹 검색(공식 포럼·문서·스택오버플로) + 벤더 문서(삼성/구글 등).
- 이유: 혼자 추측으로 삽질하면 몇 시간을 날린다. 실제 사례(2026-08-31): 통화 화면 위 테두리 오버레이가 안 떠서 **몇 시간을 헛다리**(z-order·렌더링·FGS·Compose→View 등) 짚었는데, 사장님이 "GitHub 뒤져봐" 한 마디에 **한 번의 웹/포럼 조사로 결정적 단서**(삼성 Auto Blocker·**미검증 설치출처는 통화 중 오버레이 제한**)를 찾았다. 진작 조사했으면 그 시간을 다 아꼈다.
- 순서: 시도1·2·3 실패 → **멈춤** → 레퍼런스 조사(원인 가설을 근거 있게) → 그 위에서 다시 시도. "내 추측"보다 "검증된 사례"를 우선.
- 원격 하드웨어 이슈(OEM 특성 등)일수록 특히 — 혼자 재현 디버깅엔 한계가 있으니 남의 해법부터 본다.

## 12. 🧬 두 벌 만들지 않기 — **고치기 전에 세는 절차** (2026-10-02 사장님 지시)

사장님: *"앱 업그레이드를 하면서 **반복 지속적으로 터지는** 문제를 방지하려고 보는 거다"*
사장님: *"「두 벌 만들지 않기」 이러면 솔직히 모를 것 같은데? **구체적으로 가이드**를 알려줘야 하지 않을까?"*

맞다. 「두 벌 만들지 마라」는 **원칙이라 읽어도 뭘 할지 모른다.** 그래서 아래는 **그대로 따라 하는 절차**다.

> 사장님이 주신 「중복 생성 및 파편화 절대 금지 원칙」(2026-10-02)을 이 절차에 합쳤다.
> **겹치는 건 안 적고 빠진 것만** 넣었다(이 문서에도 두 벌 금지를 적용) —
> 넣은 것: **12-C 의 0곳·공용이 이미 있을 때** · **12-D 깨질까 봐 옆에 만들기 금지** · **12-F 끝낸 뒤 보고**.

> 왜 이게 재발의 뿌리인가: 키보드 여백을 **세 번** 터뜨렸다(9/26 · 9/27 · 10/2).
> 매번 "고쳤습니다" 라고 보고했는데, **같은 셈이 다른 이름으로** 남아 또 터졌다.
> 고치는 실력이 아니라 **고치기 전에 세지 않은 것**이 원인이다.

---

### 12-A. 🚦 이 절차를 **언제** 밟나 — 하나라도 맞으면 무조건

- 사장님이 **「또 그러네」 · 「고쳤다더니」 · 「아직도 안 돼」** 라고 한다 → **백 퍼센트 두 벌이다.** 세고 시작.
- **화면에 보이는 것**을 바꾼다 (문구·버튼·색·여백·딱지·빈 화면)
- **계산**을 바꾼다 (돈·날짜·거리·개수·번호 맞추기)
- **새 화면/새 파일**을 만든다 → 같은 일을 하는 게 이미 있나 먼저 본다
- 서버와 **같은 규칙**을 앱에도 적는다 (예: 0원은 「서비스」 — 양쪽에 같은 규칙이 있다)

### 12-B. 🔎 **세는 법** — 이름을 여섯 갈래로 찾는다

같은 뜻인데 **글자가 다르면 grep 에 안 걸린다.** 이게 세 번 터진 이유다.
그래서 **아래 여섯 가지를 다 돌려본다.** (하나라도 생략하면 또 남는다)

```bash
cd /d/dev/CallFollowCRM/app/src/main/java/com/detailline/callfollowcrm

# ① 영어 함수/속성 이름 그대로
grep -rn "imePadding" --include=*.kt .

# ② 그 일을 하는 **안드로이드/라이브러리 API 이름** (우리가 감싸기 전 날것)
grep -rn "WindowInsets" --include=*.kt .

# ③ **한국어 뜻**으로 주석을 뒤진다 — 주석이 같은 일을 가리킨다
grep -rn "키보드\|여백\|가림" --include=*.kt .

# ④ **값 자체** (숫자·색·문자열 — 이름 없이 박아둔 것)
grep -rnE "1_400_000|0xFF3182F6|\"오늘\"" --include=*.kt .

# ⑤ 비슷한 **파일 이름**
find . -iname "*keyboard*" -o -iname "*inset*" -o -iname "*bar*"

# ⑥ **시험도 두 벌이 된다** — 폴더가 달라도 같은 이름이면 같은 걸 또 본다
#   (2026-10-03: util 폴더에 JobOrderTest 를 새로 만들었는데 뿌리에 이미 같은 이름이 있었다.
#    `util/` 폴더만 봐서 못 찾았다. 네 번째 같은 실수)
find app/src/test -name "*Test.kt" -exec basename {} \; | sort | uniq -d
```

**찾은 수를 사장님께 말한다** — "N 군데입니다" 를 먼저 보고하고 고친다.

### 12-C. 📊 센 수에 따라 **할 일이 정해진다**

| 센 결과 | 무엇을 하나 |
|---|---|
| **0곳 — 완전 신규** | **처음부터 공용 자리에 만든다**(12-E 1단계). 화면 파일 안에 셈을 적지 않는다 — 두 번째 화면이 생기는 순간 그게 **두 벌의 시작**이다. |
| **공용이 이미 1개 있다** | 새로 짜지 않고 **그걸 쓴다.** 아래 「공용이 있는 자리」 표를 먼저 본다. |
| **고칠 자리가 1곳** | 그냥 고친다. 끝. |
| **2~5곳 (이미 파편화됨)** | **절대 옆에 3번째를 만들지 않는다.** **먼저 공용 하나로 합친다** → 그 다음 고친다. 한 곳만 고치면 **반드시 다시 터진다.** |
| **6곳 이상** | 사장님께 **"N곳입니다, 합치는 데 시간이 더 걸립니다"** 를 먼저 말하고 합친다. |
| **서버에도 같은 규칙이 있다** | 코드를 나눌 수 없으니 **양쪽에 같은 규칙을 적고, 서로를 주석으로 가리킨다** (`QuoteMoney.kt` ↔ `main.py` 의 `_quote_*`). |

### 12-D. 🚷 **「깨질까 봐 옆에 하나 더」가 제일 위험하다**

사장님 자료(2026-10-02): *"기존 코드가 깨질까 봐 불안해서 **옆에 새로 하나 더 만드는 방식은 절대 금지**한다."*

두 벌은 보통 악의가 아니라 **불안**에서 생긴다 — "고치면 딴 데가 깨질 것 같아서".
그런데 옆에 만들면 **그 순간엔 안 깨지고, 한 달 뒤에 한쪽만 고쳐져서 깨진다.**
(키보드 여백이 정확히 이것이었다 — 세 번 터졌다)

**그래서 기존 공용을 고친다.** 무서우면 아래 순서로 무서움을 없앤다:

1. **쓰는 곳을 전부 센다**(12-B). 몇 곳인지 알면 무서움이 줄어든다 — 모를 때가 제일 무섭다.
2. **셈만 순수 함수로 떼어 단위 테스트를 먼저 쓴다.** 그러면 고쳐도 **테스트가 알려준다.**
3. **옛 쓰임새가 깨지지 않는 길을 남긴다** — 기본값 인자, 또는 옛 이름이 새것을 부르는 한 줄.
   (예: `keyboardPadding()` · `keyboardOrNavPadding()` 는 **입구만 둘이고 셈은 `KeyboardFit` 한 곳**이다)
4. 그래도 위험하면 **만들지 말고 사장님께 묻는다** — "N곳이 걸려 있습니다, 합칠까요?"

- ❌ **금지:** 이름만 바꿔 복사 (`XxxNew` · `Xxx2` · `XxxV2` · `XxxCopy`), 「임시로」 낸 두 번째 길
- ⚠️ 공용을 고쳤으면 **부르는 곳을 전부 찾아 같이 고친다.** 한 곳이라도 빠지면 그게 다음 사고다.

### 12-E. 🔧 **합치는 법** — 다섯 단계, 순서대로

1. **공용 파일을 만든다.** 자리는 — 셈·판단이면 `domain/`, 안드로이드가 필요하면 `util/`,
   화면 조각이면 `presentation/component/`, Modifier 면 `presentation/util/`.
2. **순수한 셈은 단위 테스트를 쓴다** (`app/src/test/` 아래, 이름은 `<공용이름>Test`).
   폰에서 눈으로 못 보는 건 **테스트가 대신 본다** — 실측값을 테스트에 박아둔다
   (예: `KeyboardFitTest` 에 S23U 의 991 / 316 / 675 가 박혀 있다).
3. **찾은 N곳을 전부 바꾼다.** 하나라도 남기면 안 한 것과 같다.
   바꾼 뒤 **12-B 의 여섯 갈래를 다시 돌려 0 인지 확인**한다.
4. **가드 규칙을 추가한다** → `tools/dup_guard.gradle.kts` 의 `dupRules` 에 한 칸.
   ```kotlin
   DupRule(
       id = "내-규칙-이름",
       regex = Regex("""막고 싶은 옛 표기"""),
       instead = "대신 이걸 쓰세요  (경로)",
       homes = listOf("/util/내공용.kt")   // 공용 자기 집은 세지 않는다
   ),
   ```
   그리고 `gradlew dupBaselineUpdate` (**줄였을 때만**).
5. **§12 표에 한 줄 적는다.** → 안 적으면 **빌드가 실패한다**(12-H).

### 12-F. 🍃 **큰 화면을 안전하게 줄이는 법 — 잎부터 뗀다** (2026-10-02)

2,000줄 넘는 화면이 8개다. **통째로 쪼개는 건 지금 더 위험하다**(Fable ✋ — 상태 100개·
다이얼로그 48개가 얽혀 있고 30일에 80번 바뀐다). 그래서 **잎부터** 뗀다.

**잎(leaf)** = 그 파일의 **다른 private 이름(함수·값·타입)을 하나도 안 쓰는** 최상위 private 선언.

1. 잎을 고른다. **같은 패키지**의 새 파일로 **그대로 옮긴다.**
2. `private` → `internal` **한 글자만** 바꾼다. 같은 패키지에선 `internal` 이 그냥 보이니
   **부르는 곳은 하나도 안 바뀐다.** (= 사실상 순수 이동, 되돌리기도 쉽다)
3. **같은 패키지 다른 파일과 이름이 겹치는지 먼저 확인**한다. 겹치면 올릴 수 없다.
4. 새 파일은 **뜻이 통하는 묶음**으로 묶고 **1,200줄을 넘기지 않는다**(`size_guard` 와 같은 선).
   줄 수로만 자르면 `...Parts2` 같은 이름이 나오고, 그건 `rules_guard` ④ 가 잡는다.
5. **순서가 있다** — 작은 도우미를 먼저 빼면, 그걸 쓰던 카드가 **그다음에 잎이 된다.** 한 바퀴 더 돌린다.
6. `assembleRelease` → 컴파일러가 최종 심판. 그다음 **폰에서 그 화면을 눈으로** 본다.
7. `style_guard` 가 새 파일을 「새 화면」으로 잡는다 — **총합이 안 늘었는지 확인하고**
   (늘지 않았다면 자리만 옮긴 것) `styleBaselineUpdate` · `sizeBaselineUpdate`.

**실제(2026-10-02)**: `ChatScreen.kt` **6,893 → 5,519줄**. 잎 40개를 뜻대로 5파일에 나눠 옮김 —
`ChatScreenHelpers` · `ChatTimelineSegments` · `ChatAskCards` · `ChatEstimateSheet` · `ChatSmallParts`.
컴파일 0에러 · 테스트 779건 통과 · 폰에서 대화 화면(접수서·발행·통화 카드·검색줄) 확인 · 크래시 0.

### 12-G. 🧾 **끝낸 뒤 다시 세고, 센 결과를 보고한다**

사장님 자료(2026-10-02): *"작업 결과물 제출 전, 방금 만든 것이 기존 코드와 **의미적으로 중복되지 않는지 한 번 더 확인**하고 결과를 요약 보고한다."*

- 끝났다고 말하기 **전에** 12-B 의 **여섯 갈래를 다시 돌린다.**
- 보고에 **숫자를 적는다**:
  「① 옛 표기 N곳 → 0곳  ② 새 공용 1개(쓰는 곳 M곳)  ③ 가드 규칙 추가함  ④ 표에 한 줄 적음  ⑤ 표시·소비 지점 N곳 다 확인(바꾼 것 X·둬도 됨 Y) — §12-K」
- **숫자 없이 "고쳤습니다" 라고 하면 안 고친 것과 구별이 안 된다** — 세 번 다 그렇게 보고했다.
- `gradlew assembleRelease` 를 돌려 **`BUILD=0` 과 `[dup]`·`[rules]` 줄을 눈으로 보고** 보고한다.

### 12-H. 🤖 이제 **빌드가 대신 센다** (사람 기억에 안 맡긴다)

> 가드 **7개**가 `assembleRelease`·`bundleRelease` 에 걸려 있다 —
> `compose` · `brand` · `dup` · `style` · `rules` · `save` · `size`.
> 전부 **기준선 방식**이다: 지금 숫자를 적어두고 **늘어나면 실패**. 줄이는 건 환영.

사람 기억으로는 안 지켜졌다 — **룰을 적은 그날 세 번 안 지켰다**(SaveGuard · PhotoModel · QuoteMoney).
그래서 두 가드가 대신 본다.

| 가드 | 무엇을 막나 | 실패하면 |
|---|---|---|
| `tools/dup_guard.gradle.kts` | 옛 표기가 **늘어나면** (29가지 규칙) | 「두 벌로 적힌 곳이 늘었습니다」 |
| `tools/save_guard.gradle.kts` | **사장님이 누른 저장**인데 실패해도 화면이 말하지 않는 곳이 **늘어나면** (지금 **0곳** — 11곳 다 봤다. 조용해도 되는 건 `save-silent-ok` 로 이유를 적어둠) | 「조용히 실패하는 곳이 생겼습니다」 |
| `tools/size_guard.gradle.kts` | 1,200줄 넘는 파일이 **더 커지면**(여유 40줄 · 지금 14개 38,787줄) | 「화면 파일이 더 커졌습니다」 |
| `tools/rules_guard.gradle.kts` | ① 문서가 **없는 파일**을 가리킴 ② 가드 목록·숫자가 문서와 다름 ③ **새로 공용이 됐는데 §12 표에 없음** ④ `XxxNew`·`Xxx2` 같은 **복사본 이름** ⑤ **스펙 출처**(`docs/PROTOTYPES.md`)가 비거나 썩음 | 「룰 문서가 코드와 어긋났습니다」 |

**`dup_guard` 가 지금 막는 29가지** — 이게 **빌드가 막아주는 전부**다:
`keyboard-pad` · `day-start` · `month-start` · `upload-cap` · `phone-key` · `dial-tel` · `dialog-white` · `drag-reorder` · `customer-insert-raw` · `rep-job` · `collab-freq-local` · `sms-intent-raw` · `okhttp-raw` · `outbox-direct-send` · `balance-paid-stamp` · `deposit-paid-stamp` · `inbox-ad-inline` · `collab-rep-fallback` · `collab-event-notify` · `thread-classify-raw` · `avatar-tints` · `money-format-raw` · `short-date-raw` · `time-label-raw` · `snackbar-raw` · `date-range-picker` · `new-inquiry` · `collab-stepper`

→ **아래 「공용이 있는 자리」 표의 나머지 줄은 사람이 지켜야 한다.** "빌드가 막아줄 거야" 라고 믿지 말 것.

협업 사진 대표 직접 선택 셈은 `collab-photo-pick`으로 막는다.

- **공용 전체 목록은 `tools/shared_baseline.txt` 에 빌드가 직접 적는다** (지금 24개).
  3곳 이상에서 쓰이기 시작한 파일이 생기면 **표에 적으라고 빌드가 멈춘다.**
- ⚠️ 가드는 **`assembleRelease`·`bundleRelease` 에만** 걸린다. `assembleDebug` 는 다 통과한다.
- ⚠️ 가드는 **주석도 센다.** 주석에 옛 표기를 적기만 해도 실패한다 — 말을 바꿔 적는다.
- ⚠️ 가드는 **이미 아는 것만** 막는다. 그래서 12-B(세기)를 건너뛰면 소용없다.
- ⚠️ 뒷문(`-PskipDupCheck` / `-PskipRulesCheck` 등)은 **사장님이 쓰라고 할 때만.**

### 12-I. ✅ 두 벌이 **맞는** 경우 — 가르는 잣대는 하나

> **"저쪽이 바뀌면 이쪽도 반드시 같이 바뀌어야 하나?"**

- **예 → 한 곳이어야 한다.** (키보드 여백 · 번호 맞추기 · 오늘 0시 · 사진 크게 보기)
- **아니오 → 둘이어도 된다.** 역할이 다른 **겹겹의 문**은 두 벌이 아니다.
  (예: 지난 날짜 협업 수락을 **앱도 막고 서버도 막는다** — 앱은 미리 알려주는 쪽,
   서버는 옛 버전까지 끝내 막는 쪽. 하나가 뚫려도 다른 하나가 막는다.)

겉모양이 같은지로 보지 말고 **같이 고쳐야 하는지**로 본다.

### 12-J. 🧪 실제 사례 — 키보드 여백 (세 번 터진 것)

```
❌ 터지던 모양 — 같은 셈이 세 가지 글자로
   화면 A:  Modifier.imePadding()
   화면 B:  Modifier.windowInsetsPadding(WindowInsets.ime)
   화면 C:  Modifier.windowInsetsPadding(keyboardClearance)
   → 9/26 에 18곳을 고쳤는데 다른 표기 12곳이 남아 **하루 만에 또** 났다

✅ 지금 모양 — 셈은 한 곳, 입구는 둘
   domain/ui/KeyboardFit.kt          ← 셈 (순수 함수 + 단위 테스트 7개)
   presentation/util/SystemBars.kt   ← 입구
       Modifier.keyboardPadding()        (흐르는 내용)
       Modifier.keyboardOrNavPadding()   (바닥에 붙는 것)
   tools/dup_guard: keyboard-pad 규칙이 옛 표기 세 가지를 **전부** 막는다
```

### 12-K. 🔗 한 군데를 고치면 — **그 데이터가 보이는 곳을 전부 훑는다** (2026-10-08 사장님 지시)

사장님: *"내가 하나를 수정시키면 그 부분만 보는 게 아니라 **연결된 UI는 다 봐야지. 연결된 코드도 검토**해야 하고."*

§12-B~E 는 「**두 벌(중복)**이 있나」를 세는 절차다. 이건 그 옆의 다른 실수 — **한 기능을 손대면 그 데이터가
그려지는/읽히는 연결 지점을 빠뜨리는 것**을 막는다. 둘은 다르다: 중복이 아니어도, **한 곳만 새 모양으로 바꾸고
나머지는 옛 모양으로 남겨두면** 그게 다음 어긋남이다.

> 실제(2026-10-08): 간단 일정에 `days`(여러 날) 칸 하나를 더했다. 그런데 그 데이터가 보이는 곳은
> **달력 점·날짜별 카드·고치기 창·「방금 N건」 목록·달력 범례** 다섯 군데였는데, 처음엔 **네 곳만** 보고 끝내려 했다.
> 사장님이 "연결된 거 다 봐야지" 한 뒤에야 다섯째가 드러났다.

**그래서 — 칸·상태·규칙을 바꾸면 (새로 만들든 모양을 바꾸든):**

1. **그 데이터를 그리는/읽는 곳을 grep 으로 전부 센다** (§12-B 여섯 갈래 그대로 — 엔티티 이름 · 속성 이름 ·
   한국어 주석 · StateFlow/Repository 이름). "화면 하나 고치는 건데" 같아 보여도 **먼저 센다.**
   예: `grep -rn "SimpleEvent\|simpleDayStarts\|simpleForSelected\|\.days\b" --include=*.kt`
2. **나온 N곳을 한 줄씩 적어** — 각각 **새 모양으로 바꿀 곳인지, 그대로 둬도 되는 곳인지** 판단한다.
   "안 바꿔도 되는 곳" 이라고 **판단한 것도 보고에 적는다** (빠뜨린 것과 "봤는데 둬도 됨"을 구별).
3. **연결된 코드(ViewModel·Repository·동기화·알림·위젯)도 같이 본다** — 화면만이 아니다. 데이터 모양이 바뀌면
   그걸 **서버로 올리거나(CalendarSyncManager) 알림으로 띄우는(ReminderWorker)** 쪽도 연결 지점이다.
4. 끝내기 보고(§12-G)에 **「표시·소비 지점 N곳 다 확인 (바꾼 것 X · 둬도 됨 Y)」** 한 줄을 넣는다.

- ❌ **금지:** 사장님이 가리킨 **그 화면 하나만** 고치고 끝내기. (나머지가 옛 모양으로 남으면 "왜 여긴 안 바뀜?"이 온다)
- ✅ **필수:** 고치기 **전에** 연결 지점을 세어 사장님께 먼저 말하고("N곳에 보입니다"), 전부 훑은 뒤 바꾼다.

### 📌 공용이 있는 자리 (여기 것을 쓴다 · 새로 짜지 않는다)

| 무엇 | 공용 | 쓰지 말 것 |
|---|---|---|
| 키보드 여백 | `Modifier.keyboardPadding()` / `.keyboardOrNavPadding()` (`presentation/util/SystemBars.kt`, 셈은 `domain/ui/KeyboardFit.kt`) | `imePadding()`, `windowInsetsPadding(ime/keyboardClearance)` |
| 전화번호 맞추기 | `util/PhoneKey.kt` | `takeLast(8)`, 글자 그대로 비교 |
| 두 번호가 **같은 상대인가**(짧은 번호 114·100 등은 **번호 전체가 같아야** · 보통 번호는 끝 8자리) | `util/PhoneMatch.kt` — `same`·`keyOf`·`isShort`. 조회가 `LIKE '%'+suffix` 면 `isShort` 로 갈라 짧은 번호는 정확일치 쿼리로(통화 기록·녹음·요약) | 화면·DAO 에서 `takeLast(8)` 직접, 짧은 번호를 `LIKE '%'+suffix` 로 그냥 조회(2026-10-27: 통화조회가 114 방에 「…0114」 남의 통화를 끌어옴) |
| 전화번호 보여주기 | `util/PhoneNumberFormatter.kt` | 하이픈 직접 끼우기 |
| 오늘 0시·날짜 경계 | `util/DateTimeUtils.startOfDay(ms)` | `set(HOUR_OF_DAY, 0)` |
| 달의 시작·달 넘기기 | `util/DateTimeUtils.startOfMonth(ms)` / `.shiftMonth(anchor, delta)` | `set(DAY_OF_MONTH, 1)`, `monthStartOf`·`monthAnchor(Of)`·`shiftMonth(Ms)` 를 화면마다 새로 |
| 짧은 날짜 「10/8」(연도·요일 없이) — 앱 표준은 **슬래시** | `util/DateTimeUtils.formatMonthDay(ms)` (`formatDateOnly` 는 입구) — 요일 붙으면 `formatDateLabel`(「10/8(수)」) · 올해 아니면 연도까지 `formatShortKoreanDate` | 화면에서 `SimpleDateFormat` 으로 짧은 날짜 새로 만들기, 점 표기(2026-10-18 UX 감사: 협업 3곳만 「10.8」·「10.08」이라 같은 앱이 아닌 것처럼 보였다), `${MONTH+1}/${DAY}` 손조립 |
| 시각 글자 「오전 9시」·「오후 1시 30분」(정각은 분 없이 · 자정 오전 12시 · 정오 오후 12시) | `util/DateTimeUtils.timeLabel(hour, minute)` / `.timeLabel(ms)` (`formatWorkMinutes(minutes)` · `CollabDayCheck.timeLabel` 은 입구) — 출근 시간 칩·예약 발송 안내·조용한 시간·백업 시각·협업 시각·마지막 동기화가 같은 글자 | 화면마다 오전/오후 직접 조립(2026-10-18 UX 감사: 8곳 복붙), `SimpleDateFormat("a h:mm")` 의 「오전 9:00」 꼴(예외: 예약 시각 시트 「🕐 오전 9:00」 칩은 프로토 56gF4zzg 글자 그대로) |
| 돈 보여주기(콤마·만 단위 **내림**·정확히) | `util/MoneyFormatter.kt` — `won`(「1,200,000원」) · `manwonShort`(내림 「37만원」, 좁은 자리) · `manwonShortOrWon`(만 미만은 원) · `manwonOrWon`(정확히, 손님이 읽는 글) · `grouped`(숫자만 콤마) · `manOf`(원→만 수) | `String.format("%,d")`·`NumberFormat` 직접, `won / 10_000` 을 화면에서, `Math.round` 로 만 단위(2026-10-18: 두 곳만 반올림이라 375,000원이 홈 「37만」·달력 「38만」) |
| 「완료」(작업 끝)·「완납」(돈까지) 판정 — 목록 딱지·건 카드·검색·`CustomerEntity.isWorkDone` 이 같은 자 | `domain/job/Completion.kt` — `Completion.stageOf(c/j)` → `CompletionStage.IN_PROGRESS/DONE/PAID_OFF`(`.label` 「진행 중/완료/완납」) · `Completion.isDone` · 끝난 상태 글자 묶음은 `DONE_STATUSES`(`presentation/component/CustomerStatusTag.kt`) | 화면에서 `workCompletedAt != null`·`balancePaidAt != null` 로 직접 판정, 「완료」를 돈까지 받은 뜻으로 쓰기(2026-10-18: 목록은 「완료 = 돈까지」, 카드는 「완료 = 작업만」이라 한 손님이 카드엔 완료·목록엔 잔금미수) |
| 사진 크게 보기·돌리기 | `presentation/component/PhotoViewer.kt` | 화면마다 Dialog 새로 만들기 |
| 사진에 **펜 표시**(크게 보기 펜 모드 · 완료 뒤 한 번 묻기) — **그린 걸로 그 자리 교체**. ① 현장사진: 「저장할까요?」 → 교체+갤러리 저장(진짜 원본은 갤러리에 있어 안전) ② 보낼 첨부: 「표시할까요?」 → 그 보낼 사진만 교체(2026-10-25) | 좌표 `domain/ui/PhotoFit.kt`(순수+시험) · 획 `domain/ui/PhotoMark.kt`(`MarkStroke`) · 합성 `util/PhotoMarkRenderer.kt`(`render`(경로/URI)→비트맵 · `renderToFileUri`(URI, FileProvider)) · 색 `presentation/theme/PenPalette.kt` · 드로잉·확인창은 `FullscreenPhotoViewer`(PenStage) 한 곳. 입구: 현장사진 `onSaveMarked` → `CustomerDetailViewModel.saveMarkedPhoto` → `SitePhotoRepository.markReplaceAndSave`(교체 `replaceWithBitmap`+`RecordShot.save`) · 보낼 첨부 `onMarkAttachment` → `renderToFileUri` 로 `attachedPhotos` 그 자리 교체(ChatScreen) | 화면마다 Canvas 그리기·좌표 변환 새로, 펜 색 hex 직접 박기, 화면에서 사진 파일 직접 덮어쓰기, 첨부 드로잉 뷰어 따로 만들기 |
| 채팅 **사진 첨부**(카톡식 — 시트에서 고르면 크게 보기 → [펜] 눌러 그리기 → 「첨부」=입력칸에 담기) · **몇 장까지 고르나**(토글·한도·겹침 한 번만) | 시트·권한·카메라·펜 열기 `presentation/screen/chat/ChatPhotoPickerSheet.kt`(`ChatPhotoPickerHost` 입구 하나 · `attachCapped` 로 시스템 선택기 것도 같은 한도) · 바로 펜 `FullscreenPhotoViewer(onAttachDirect)` · 셈 `domain/ui/PickLimit.kt`(`toggle`·`isFull`·`merge`·`dropped`·`CHAT_MAX`, 순수+시험 — 현장 사진 선택창 `SitePhotoDatePicker` 도 같은 `toggle`) · 사진첩 읽기 `DeviceGalleryRepository` · 부분 허용 띠 `PartialAccessBar` | 채팅에 사진 고르는 시트·펜 편집기를 또 만들기, `MediaStore` 쿼리 새로, `attachedPhotos + uris` 로 한도 없이 붙이기, 화면마다 `when { in selected … size >= max … }` 고르기 셈 새로 |
| 사진 불러오기(돌린 게 반영되게) | `util/PhotoModel.of(context, 경로)` | `ImageRequest` 직접 |
| 서버 base64 사진 → **목표 크기로 축소 디코딩**(OOM 방지 · 썸네일은 작게 `targetPx=512`, 크게보기는 `2048`) | `util/ImageDownsample.kt` — `decodeDataUrl`·`decodeBytes`. 협업·팀 사진이 같은 방식. 크게보기는 `ViewerPhoto.OfRemote` 가 원본 dataUrl 에서 2048 재디코딩(썸네일만 키우면 흐림, 2026-11-11) | `BitmapFactory.decodeByteArray` 로 inSampleSize 없이 통째 디코딩(구형폰 OOM), 512 썸네일을 크게보기까지 그대로 쓰기 |
| 전화 걸기 | `util/PhoneDialer.kt` | `"tel:" ` URI 직접 |
| 저장 실패를 **화면에 말하기** | `presentation/util/SaveGuard.kt` | `runCatching` 으로 덮고 조용히 넘기기 |
| 대표 건 고르기 | `domain/job/RepresentativeJob.kt` | `firstOrNull { … >= today } ?: last()` 를 직접 |
| 협업 대표사진 선택(지정 ID 우선, 없거나 삭제됐으면 목록 첫 사진) | `domain/collab/CollabRepPhoto.kt` — `pick(photos, chosenPhotoId)`; 선택 저장은 `AppPreferences.collabRepPhoto`, 딱지와 내 기록이 함께 사용 | 화면·기록에서 대표 선택 폴백을 다시 구현 |
| 그날 갈 곳 순서 | `domain/schedule/DayOrder.kt` | 화면에서 직접 시각 파싱 |
| A/S 가 그 날을 덮나·덮는 날 목록(무료·시공과 **별개**) | `domain/schedule/AsSchedule.kt` — `coversDay` · `coveredDayStarts`. 홈 띠·일정 탭(`asCoversDay` 입구)·위젯이 같은 판정 | 화면·위젯마다 `asScheduledDate..+days` 직접 전개, `asScheduledDate != null` 로 직접 판정(2026-11-11: 홈이 A/S 를 안 봐 "오늘 일정 없어요") |
| 한 건(JobEntity)을 **그 건의 고객 카드 사본**으로(일정·날짜·주소·**돈·완료까지 그 건 것**) | `domain/job/JobCardRow.kt` — `rowOf(customer, job)` (일정 탭·달력·고객 상세 건 카드가 부름) | 화면·VM 에서 `c.copy(scheduledWorkDate = j.…)` 를 직접(돈을 안 옮기면 2차 날짜에 1차 돈·완납이 묻어난다 — 2026-10-05 짬뽕 전표) |
| 달력 칸 「지역 [금액]」(금액 토글 — 만원 숫자만·없으면 「–」) | `domain/schedule/CalendarMoneyLabel.kt` — `moneyOf(totalWon, show)` · `plain(region, money)`. 토글 기억은 `AppPreferences.scheduleShowMoney` 한 칸, 그리기는 `CalRegionBar(…, money)` 한 곳 | 화면에서 `totalAmount / 10000`·`"[–]"` 직접, 토글을 화면 상태로만 들고 있기 |
| 홈 띠 쪽 넘기기·「(1/2)」 | `domain/schedule/TodayBandPages.kt` | 화면에서 `if (total > 1) "(${page+1}/$total)"` 를 직접 |
| 협업 날짜 판단 | `domain/collab/CollabDayCheck.kt` | 화면에서 날짜 비교 |
| 협업 요청 **만료**(공유 후 24시간 = 수락 유효시간) + **앵커**(서버 공유시각 or 로컬 첫 관측) | `domain/collab/CollabInviteExpiry.kt` — `TTL_MS`·`TTL_HOURS`·`isExpired`·`remainingHours` + 앵커폴백 `anchorOf`·`isExpiredWithAnchor`·`remainingHoursWithAnchor`. 칩·일정 배지·상대 수락 화면(`SharedSiteViewModel.acceptExpired/requestFullyExpired`)·**홈 받은요청 카드**(`CollabEventCenter.pollInvites` 가 만료분 제외 → 배지·카드 자동 반영)·서버(`_SHARE_TTL_MS`)가 **같은 값·같은 앵커**. `ACCEPT_VALID_MS`·`COLLAB_ACCEPT_MS` 는 별칭 | 화면마다 `12h`/`24h` 직접 적기(2026-10-21: 칩 24h인데 수락화면 12h), `createdAt>0 ? : firstSeen` 앵커를 화면마다 또(2026-10-22: 홈 카드가 만료를 안 봐 죽은 요청에 '수락하러 가기'), 「N시간」 숫자 직접 |
| 보류 손님 판정·풀림·안부 넛지(3주) | `domain/customer/OnHold.kt` (`CustomerEntity.isOnHold` 가 이걸 부름) | 화면에서 `onHoldAt != null` 직접, 날짜 잡힐 때 화면마다 `onHoldAt = null`, 「3주」 숫자 직접 |
| 협업 요청 고르기·취소 판단 | `domain/collab/CollabRequestSelection.kt` | 시트에서 `reqKeys.any { it !in selected }` 를 직접 |
| 협업 상대 **보이는 이름**(① 내가 저장/지은 이름 → ② 상대가 등록한 사업자명 → ③ 번호 010-0000-0000) | `domain/collab/CollabDisplayName.kt` — `merge(nickname, partnerName?, accepted)`(순수+시험). 거는 자리는 `ScheduleViewModel.loadCollabAssignments` 한 곳(by-me `partner_name` 을 shareId 로). 저장된 번호→명부 상호 교정은 `ScheduleViewModel.resolveCollabNamesFromContacts` 가 원본에 1회. 원본 이름(명부·`collabAssignments`)은 보여줄 때만 고른다 | 화면에서 `"$partnerName($name)"` 직접 조립, 번호를 생으로 보여주기(2026-10-27: 「협업 사장(탄성 파인)」·일정과 고객상세 **두 이름**이었다 → 내 이름 우선 하나로) |
| 협업 배정 한 줄(건별 days 파싱·판단·떠돌이·이 건에 붙이기·건 날짜 집합) | `domain/collab/CollabAssignmentLine.kt` — `forJob(raw, customerId, jobDayStart)` · `unassigned` · `assignDays` · `daysOfJob` | `collabAssignments` 문자열을 화면에서 직접 `split("|")`, 날짜 없는 줄을 대표 건 날짜로 폴백(2026-10-15: 1차 협업이 2차 카드로 갔다), `(0 until scheduledWorkDays).map{…}` 손계산 |
| 협업 사장과 **함께한 현장**(받음/준 **양방향** 묶기·협업 사장 **판정**·달 묶기·일당 합) — 협업 사장이면 고객상세를 전용 화면으로 | `domain/collab/CollabTogether.kt` — `build(received, given)`·`monthsOf`·`isPartner`(순수+시험). 받음=`withMe`(ownerPhone 매칭)·준=`byMe`(collabAssignments shareId 매칭). 달 묶기·일당 합은 `CollabPartnerGroups`(ymOf·wageOf) 재사용. 화면은 `presentation/screen/customer/CustomerCollabScreen.kt` | 화면에서 받음/준을 직접 합치기, `withMe`/`byMe` 날짜 비교로 협업 사장 직접 판정, 달 묶기·일당 합 새로 세기 |
| 공유받은 현장 **업체별 → 달별** 묶기(번호+이름으로 가르기·빈 이름은 뒤 4자리·서버 §B 합계 보강·완료 일당 합) / **내가 공유한 현장**은 **상대 번호로** 묶기(상호 "탄성코트/탄성로트"처럼 갈려도 번호 같으면 한 업체 · 수락 전은 「수락 대기」 한 묶음 맨 위 · 2026-12-01) | `domain/collab/CollabPartnerGroups.kt` — `group(sites)` · `groupByPartner(sites)`(by-me · `Group.pending`) · `merge(local, serverPartners)` · `byMonth(sites)` · `displayName` (달 경계는 `SharedSiteRepository.ymOf`) · 업체 줄은 `PartnerRow(g, onClick, showWage)` 하나(`presentation/screen/sharedsite/SharedSiteMyShared.kt`) | 화면에서 `groupBy { ownerPhone }`·`groupBy { partnerName }` 직접, 서버 §B 를 그대로 목록으로(2026-10-16: 해시줄눈·하우스픽·태그줄눈이 「사장님」 한 줄로 뭉쳤다 — §B 는 번호로만 묶고 이름은 가입자 명부), `openPartner.sites.forEach` 평면 나열, 내가 공유한 쪽에 업체 줄을 따로 복사 |
| 협업 진행 알림 **한 번만**(FCM·폴링이 같은 이벤트를 각각 들고 와도) | `NotificationHelper.showCollabEvent` 문 하나 + 그 안의 게이트(셈은 `domain/collab/CollabNotifyDedup.kt`, 기억은 `prefs.collabNotifiedKeys`) | 협업 진행 채널(`CHANNEL_COLLAB_DEPARTED` 등)로 `showProtoPush` 직접, 부르는 쪽에서 「본 이벤트」를 따로 기억(2026-10-15: FCM 과 폴링이 각자 기억해 센터에 두 줄씩) |
| 협업 진행 **단계 그림 셈**(수락→출발→도착→완료 · 점 상태·연결 막대 on/off·라벨) — 푸시 알림(RemoteViews)과 인앱 알림센터(Compose)가 **같은 그림** | `domain/collab/CollabProgressSteps.kt` — `cells(reached)`(점 `DotState`·막대·라벨, 순수+시험)·`labels`·`orderOf`·`line`. 푸시는 `service/CollabStepNotifier.kt`(buildView), 센터는 `presentation/screen/notification/NotificationCenterScreen.kt`(CollabStepCard)가 부른다. 진행 기억(reached/times)은 `CollabStepNotifier`(prefs.collabProgressJson) 한 곳·`progressOf` 로 읽음 | 화면·알림마다 단계 점·막대를 직접 그리기, 「수락/출발/도착/완료」 글자·순서를 따로, 진행 기억을 화면이 또 들기 |
| 협업 진행 **4단계 가로 눈금**(배정·출발·도착·완료 — **인앱** 현장상세·상대진행용. 끝낸 단계=초록 ✓, 그다음=파란 번호 '지금') | `presentation/component/CollabStepper.kt` — `CollabStepper(reachedIdx)`. 공유받은 현장상세(SharedSiteScreen)·고객상세 상대진행(CustomerCollabParts)이 같이 씀 | 화면마다 `listOf("배정","출발","도착","완료")` + `i < curIdx` 눈금 새로(2026-11-24: 두 벌이라 도달 단계를 '지금'으로 찍어 출발해도 출발이 체크 안 됐다). 쿠팡식 푸시 트래커는 `CollabProgressSteps`(역할 달라 별개 §12-I) |
| 견적 돈 셈(서비스·할인) | `domain/quote/QuoteMoney.kt` | 화면에서 0원·「할인」 직접 판단 |
| 돈 계산(정산) | `domain/settlement/SettlementCalc.kt` | 화면에서 직접 합산 |
| 주소 뽑기 | `util/AddressExtractor.kt` | 화면에서 정규식 |
| 주소 **두 줄**(1줄 단지명 / 2줄 도로명 · 동호수, 단지 없으면 (전체, null)) — 협업 업체 내역 줄 **에서만** | `AddressExtractor.twoLine(addr)` (`util/AddressExtractor.kt`) | 화면에서 쉼표·동호수 직접 자르기, 다른 화면 제목을 이걸로 바꾸기(`siteLabel`·`roughSite` 그대로) |
| 이름 동그라미(아바타) **글자·색** — 글자 = 이모지 건너뛴 첫 글자 / 업체는 쉼표 뒤 브랜드 첫 글자, 색 = 손님 한 색(SINGLE) / 사람·업체 가르기 5색(PALETTE, 이름 해시) | `domain/ui/AvatarInitial.kt` (`of`·`brand`·`tintIndex`) + `presentation/component/AvatarTints.kt` (`SINGLE`·`PALETTE`·`forName`·`at`) — 상담함·고객·검색·팀·정산·연락처·협업 업체 7곳이 부름 | 화면마다 `private val AV_TINTS`, `name.take(1)`·`first()` 직접 (2026-10-17: 일곱 벌이라 「색은 상태에만」이 세 화면에만 먹었다) |
| 손님 목록 **제목**(번호 대신 **이름→현장명→✨요약→번호**, 같은 이름표 겹치면 번호 뒷자리 · 「현장명 보기」 토글) — 이름은 늘 1순위, 토글은 이름 없는 손님의 폴백만 바꿈 | `domain/customer/CustomerDisplayLabel.kt`(`baseLabel`·`labelsFor`, 순수+시험) — 상담함(홈 `buildHomeDisplayLabels`, 겹침은 목록 전체 판정)·검색이 같은 규칙. 토글 기억은 `AppPreferences.customerShowSite`(기본 켬). 일정·검색은 주소를 이미 밑에 보여 제목은 안 바꿈(2026-12-30) | 화면에서 `name ?: 번호` 직접, 번호를 알아볼 수 있는 이름표 대신 그대로 제목으로 |
| 상담함/문자함 가르기 | `domain/inbox/InboxClassifier.kt` · `BucketPolicy.kt` | 화면에서 직접 판단 |
| 「확실한 광고」 판정 — 알림 안 울리기(앞자리·뻔한 본문·적어둔 단어 중 하나 + 저장 고객 아님 + **인증·입금·택배면 절대 아님**) | `domain/inbox/DefiniteAd.kt` (`reason`/`isDefiniteAd`, 보호 낱말은 `util/AdHeuristics.kt` 의 `isProtectedNotice`) — 수신 알림 3곳(SmsReceiver·Application MMS 폴링·MmsDownloadedReceiver)이 부름 | 알림 자리에서 `SpamPrefix.isSpam`·`isLikelyAd`·`SpamKeywordMatch` 를 직접 조합 (2026-10-16: 인증문자를 끄면 로그인·결제를 못 한다) |
| 「이 단어가 있으면」 낱말 맞추기·낱말 정리(trim·빈 값) | `domain/inbox/SpamKeywordMatch.kt` — `hit(body, keywords, saved, replied)` 는 **저장 고객·답장한 번호를 안 가린다**. 거는 자리는 `ThreadBucketRepository.classifyLocal` 한 곳, 저장은 `AppPreferences.spamKeywords` | 화면·수신기에서 `body.contains(keyword)` 직접, 낱말 trim 을 따로 |
| 「신규 문의」 알림음·제목(미저장 **AND** 이 번호의 더 오래된 메시지 없음) — SMS·MMS훅·MMS폴링 **3경로 같은 판정** | `domain/inbox/NewInquiry.kt` — `isNew(customerExists, cachedFirstMs, thisMs)`(순수+시험). 입구는 `SmsContactCacheRepository.isNewInquiry(suffix, customer!=null, ms)`. `firstDateMsInScan`(가장 오래된 시각)으로 봐 폴링이 먼저 upsert 해도 안전 | 수신기에서 `isNewCustomer = customer == null` 직접, `seenBefore` 를 경로마다 또 (2026-11-06: 통화+문자 왕래 중인 미저장 번호가 사진 보낼 때마다 「신규」음) |
| 상담함 「답장 안 함」 한 목록 + 광고 판정(칩 숫자·칩 목록·하단 탭 점프가 **같은 목록**) | `inboxUnanswered` / `isInboxAd` (`presentation/screen/home/HomeScreenHelpers.kt`) | 화면에서 `isUnconfirmed` 와 광고 조건을 직접 조합, VM 에서 따로 세기 (2026-10-15: 셋이 각자 세서 「1인데 열면 빈 목록」) |
| 사진 업로드 한도 | `util/ImageEncoder.CAP_CHARS` | `1_400_000` 직접 |
| 협업 현장 사진 올리기(화면 나가도 끝까지·진행 알림·낙관적 썸네일) — **앱 수명 매니저**. FGS 아님(Play 안전). 썸네일은 `pending`(현장별), 완료는 `uploaded` 신호로 새로고침 | `data/repository/CollabPhotoUploadManager.kt` — `enqueue`·`pending`·`uploaded`. 입구: `SharedSiteViewModel.uploadPhotos` → 매니저. OWNER 현장사진(우체통 `SitePhotoHandler`)과는 다른 기능 | 화면·VM scope 에서 사진 업로드 루프 돌리기(나가면 취소), 포그라운드 서비스 새로 만들기 |
| 문자 보내기 | `util/SmsSender.kt` | `SmsManager` 직접 |
| 사진 첨부 발송의 **기록용 본문**(글 있으면 글·없으면 「사진 N장」) — 발송 기록과 **실패 되돌리기**가 같은 글자여야 쿼리가 맞음 | `domain/sms/PhotoSendBody.kt` — `photoSendBody(body, count)` (채팅 발송·예약 발송·MMS extra 셋이 같이 씀) | 화면·발송기마다 `if (body.isBlank()) "사진 N장"` 직접 |
| 문자앱 열기(내용 미리 채워) | `util/SmsIntentHelper.kt` — **못 열면 화면에 말한다** | `Intent(ACTION_SENDTO)` 직접 |
| 서버에 말 걸기 | `ai/Net.builder()` — **로그인 토큰이 자동으로 붙는다** | `OkHttpClient.Builder()` 직접 |
| 권한 묻기 | `util/PermissionHelper.kt` | 화면마다 런처 |
| 끌어서 순서 바꾸기 | `util/DragReorder.kt` | 화면마다 복사 |
| 완료 찍기·잔금/계약금 받음 도장(카드+건 같이) | `data/repository/WorkCompletionManager.kt` — `setCompleted` / `setBalancePaid(customerId, at, jobId)` / `setDepositPaid(customerId, at, jobId)`(계약금은 **대표 건**에) | 화면마다 따로, `customerRepository.updateBalancePaidAt`·`updateDepositPaidAt` 직접(2026-10-15: 카드에만 찍혀 건은 「금액 미입력」+「완료」 · 2026-10-30: 챗에서 계약금 찍었는데 건 버튼이 「계약금 받았어요」로 남음) |
| 로그에 번호 가리기 | `util/LogRedact.kt` | 번호를 그대로 로그 |
| 대화 화면 조각 | `presentation/screen/chat/` 의 `ChatScreenHelpers` · `ChatTimelineSegments` · `ChatAskCards` · `ChatEstimateSheet` · `ChatSmallParts` | ChatScreen.kt 안에 또 쌓기 |
| 토스 카드·큰 버튼·칩·딱지·폼 입력칸(흰 카드+그림자+18 모서리, 56 높이 버튼, 알약 칩, 8 모서리 딱지, 회색 입력칸) | `presentation/component/TossComponents.kt` — `TossCard` · `tossCardShadow` · `TossPrimaryButton`/`TossSecondaryButton` · `TossChip` · `TossBadge` · `SheetTextField` · `SheetFieldLabel`. **토큰과 다른 값(18·14·56·17sp·38)은 이 파일 머리 주석 한 곳**에 있다 — 맞추기로 하면 거기 한 줄 | 화면에서 `shadow(4.dp, 18)+background(White, 18)` 카드 틀을 손으로 새로, 파란 56 버튼 손제작(2026-10-18: 홈 밖 20파일 24곳 남음), 입력칸 `clip+background+border(1.5)` 손조립 |
| 서버로 보내는 명령(협업·사진, 오프라인 보관·재시도) | `data/outbox/Outbox.kt` (셈은 `domain/outbox/OutboxRules.kt`, 보내기는 `data/outbox/handlers/`) | 화면·매니저에서 `runCatching { sharedSiteRepository.reschedule/updateAddress/endCollab/cancel }` · `serverRepo.uploadOwnerPhoto` 직접 |
| 협업 진행(출발·도착·완료) 서버 전송 — 화면·위젯·지오펜스가 같은 payload·같은 Outbox(COLLAB_PROGRESS) | `ai/CollabProgressSubmit.kt` — `submit(container, shareId, step, auto, localProgress, mirror)` (낙관반영+payload+enqueue+미러 한 곳) | 화면·위젯·수신기마다 `JSONObject{step·partnerPhone·계좌·partnerName}` 직접 만들어 `outbox.enqueue(COLLAB_PROGRESS)` |
| 인터넷 복구 듣기 | `util/NetworkWatch.kt` | 화면마다 `ConnectivityManager` 새로 |
| 우체통이 사장님께 하는 말 | `presentation/util/OutboxWording.kt` | 화면마다 「연결되면 보내요」·「N일째」 문구 새로 |
| 하단 시트 틀(스크림+카드+그랩+키보드/네비바 여백+스크롤) | `presentation/component/AppSheet.kt` | 시트마다 `Box(scrim)+Column+keyboardOrNavPadding+verticalScroll` 새로 (빠뜨리면 스크롤·키보드·네비바 버그) |
| 확인 띠(스낵바) — 짧게(확인 1.5초·실패/되돌리기 3초)·작은 알약·탭하면 닫힘 | `AppSnackbarHost(state)` + `state.showBrief(msg[, "되돌리기"])` (`presentation/util/AppSnackbar.kt`, 몇 초인지는 `domain/ui/SnackbarTiming.kt`) | `SnackbarHost(state)` 직접, `showSnackbar(…, duration = Short)` 직접 (2026-10-19: 큰 검정 띠가 4초 동안 바닥을 가려 다음 동작을 막았다 — 9화면 전부 옮김, 옛 표기 0) |
| 빈 화면(막내 + 파란 말풍선 제목 + 회색 부제) | `MascotEmptyState(speech, sub)` (`presentation/component/MascotEmptyState.kt`) — 홈 `WaitingEmptyMascot` 도 이걸 부른다 | 화면마다 `Text("✅"/"📝"/"💰", fontSize = 36.sp)` 이모지 글리프 + 글자 두 줄 새로(폰마다 다르게 그려진다 — 2026-10-18: 7화면이 제각각이었다), 말풍선 코드 복사 |
| 고객 상세 **접힘 줄 머리**(아이콘 상자+제목+개수+›/▾, 비면 「＋ 적기」) | `CdFoldRow` (`presentation/screen/customer/CustomerDetailBits.kt`) — 고객 메모·현장 메모·팀원 메모·이 고객 문서 | 섹션마다 `Row + CdTitleIcon + Text + "▸"` 새로 (2026-10-15: 네 벌이 제각각이라 "정신없다"가 됐다) |
| 협업 현장 **날짜 기둥 줄 틀**(M.d/요일 기둥 + 1줄 진하게 + 2줄 연하게 + 상태 딱지 + 「N만」) 과 **달 머리줄**(「2026년 10월 ……… N곳」) | `CollabPillarRow` · `CollabMonthHeader` (`presentation/screen/sharedsite/SharedSiteRows.kt`) — 현장순 `FeedSiteRow` · 업체 내역 `PartnerDetailSiteRow` · 내가 공유한 `MySharedDetailRow` 셋이 같은 틀, 가라앉힌 상태색은 `collabStatusTagQuiet` | 줄마다 `Row + DatePillar + Column + 딱지` 새로, 달 머리 Row 를 화면 안에 또 (2026-10-17: 날짜 기둥이 두 벌이고 현장순은 옛 모양이었다) |
| 「입금했습니다」 카드가 **어느 돈**(계약금/잔금)을 찍을지 — 시공 전엔 잔금 절대 X | `domain/payment/PaymentClaimAnswer.kt` (알아보기는 `PaymentClaimDetector`, 찍기는 `WorkCompletionManager`) | 카드에서 `outstanding` 을 곧장 「받음」으로 (2026-10-17: 예약금 10만 「네」 한 번에 65만 완납·완료) |
| 어떤 건을 **완전히 지워도** 되나(날짜·돈·받음 도장 없음) | `domain/job/JobDeleteRule.kt` — `JobRepository.deleteJob` 과 건 카드 「이 건 지우기」 칩이 같이 씀 | 저장소·카드에서 각자 `hasMoney || date != null` / `jobBlank` 판단 (2026-10-17: 주소만 든 2차를 지울 데가 없었다) |
| 접수서 들어왔을 때 **시공일을 일정에 넣은 결과**(넣음/기존 날짜 지킴/날짜 없음) — 채팅 접수 카드 딱지 | `domain/intake/IntakeScheduleState.kt` (`REGISTERED`·`KEPT`·`NONE`·`wire`·`ofOrNull`) — 판정·저장은 `ai/IntakeSyncManager`, 표시는 `ChatTimelineSegments`(IntakeSegment)·저장 칸은 `IntakeEventEntity.scheduleState` | 화면에서 `scheduledWorkDate != null` 로 직접 「등록됨」 판단, 상태 글자를 화면마다 직접 비교 (2026-10-21: 접수서는 들어왔는데 일정 등록 여부가 안 보여 겁남) |
| 상담함/문자함 **서버 정정**(애매한 수신 1건만 Haiku 에 묻기 — 비용 가드 포함) | `ThreadServerClassifier.refineIfUnsure()` (`data/repository/ThreadServerClassifier.kt`) — 「물어볼까」는 `ServerClassifyGate` (`domain/inbox/ServerClassifyGate.kt`), 서버 호출은 `ThreadClassifyServerRepository` (`ai/ThreadClassifyServerRepository.kt`) | 수신 경로·스캔·백필에서 서버 주소를 직접 부르기 (2026-10-15: 통화요약 신규설치 burst 와 같은 사고 방지) |
| 그림 **사진첩에 저장·다른 앱으로 보내기**(한 장이든 여러 장이든 · + Canvas 글자 도구 `font`·`paint`·`fit`) | `util/RecordShot.kt` — `save(ctx, bmp, name)`(MediaStore · Q 이상 IS_PENDING) · `share(ctx, bmp, name)` / `shareAll(ctx, bmps, names)`(cacheDir/shared + FileProvider, 여러 장이면 ACTION_SEND_MULTIPLE, **실패면 false → 화면이 말한다**) | 화면마다 `MediaStore.Images` 직접 insert, `FileProvider.getUriForFile` 로 공유 길 새로, 여러 장 보내려고 `ACTION_SEND_MULTIPLE` 을 화면에서 직접, PixelCopy 로 화면 찍기(긴 서류는 잘린다) |
| 협업 **일당 정산서** — 내용(완료 건만·합계·기간·발행인) / **뽑을 달 고르기**(완료 건 있는 달만 · 기본 최근 달 · 기간 「2026년 10월」/「2026.08 – 2026.10」) / **장 나누기**(`ROWS_PER_PAGE`=18 · 합계는 마지막 장만 · 「i / N」) / 그림(1080 폭 공식 서류, 장마다 Bitmap) / 달 접기(최근 달만 펼침) | `domain/collab/SettlementStatement.kt`(`of(…, months)`·`eligible`·`pickableMonths`(=`CollabPartnerGroups.byMonth` 위)·`defaultPick`·`periodLabel`·`periodFileTag`·`paginate`·`Doc.pages/period/periodTag`, 순수+시험) · `util/SettlementShot.kt`(`render`→List<Bitmap>·`renderPage`·`fileName(doc,page,total)`·`periodText` — 저장·공유는 RecordShot 장마다/`shareAll`) · `domain/collab/MonthFold.kt`(`isOpen`·`toggle`·`latestOf`, 순수+시험) + 입구 `rememberMonthFold`/`CollabMonthHeader(open,onToggle)` (`presentation/screen/sharedsite/SharedSiteRows.kt`) | 화면에서 완료 필터·합계를 다시 세기, 화면에서 `ymOf in selected` 로 직접 거르기, 기간 글자를 화면·그림에서 따로 만들기, 줄을 `chunked(18)` 로 화면에서 직접 가르기, 달 접힘 Set 을 화면마다 따로 판단, 정산서 모양을 Compose 로 또 그리기 |
| 달 글자 `yyyy-MM` ↔ 「2026년 7월」(달 묶기 `ymOf` 와 같은 자리) | `ai/SharedSiteRepository.ymOf(ms)` · `.monthLabel(ym)` (`CollabRecordViewModel.ymOf/monthLabel` 은 입구만) | 화면·domain 에서 `split("-")` 로 「N년 M월」 또 만들기 |
| 시공일·기간 고르는 **달력**(흰 카드·좌상단 작은 원·좌우로 월 넘기기·두 번 탭=기간) — 접수서·시공기간·A/S·시공일등록·일정추가·간단일정이 **같은 달력** | `presentation/component/WorkRangeCalendar.kt`(인라인 달력) + `presentation/component/WorkRangePickerDialog.kt`(창: 달력+안내+취소/저장+비우기) + 두-탭 셈 `domain/schedule/RangePick.kt`(`tap`·`daysOf`, 순수+시험). 색만 `accent`/`rangeBg`(A/S=주황) 로 맥락 구분 — 모양은 그대로 | 화면마다 `DateRangePicker`(Material3)·회색 미니달력 새로, UTC 하루밀림 보정 손조립, 두-탭 로직 복붙(2026-10-24: 달력이 **3종류**라 사장님 "왜 캘린더 종류가 2개야?") |
| 제목 밑 설명글 — **첫 사용 때만** 보이고(제목 옆 ⓘ 로 다시) / 숨기면 안 되는 경고·안내는 **같은 모양으로 항상** | `presentation/component/FirstRunHint.kt` — `rememberFirstRunHint(key)` + 제목 옆 `HintInfoDot(state)` + `FirstRunHintText(state, text)`(첫사용) · `HelpText(text)`(항상). 글자 모양은 한 곳(11.5sp·textHint=TossTextTertiary), 본 적 있는 키는 `AppPreferences.hintSeen` 한 칸 | 화면마다 제목 밑 `Text(…, TossText*, 11~13sp)` 부제 직접(색·크기 제각각·상설 노출) — 2026-10-23 사장님 "설명글 계속 있어야하나, 첫 사용때만" |

| 유입경로 모아보기 집계(접수서 "어디서 보셨어요?" 경로별 전체 누적 + 세부 키워드) | `domain/intake/InflowStats.kt` — `aggregate(labels)` → `InflowGroup`(경로·수·세부) · `total`. 라벨은 `IntakeFormRepository` 가 만든 "네이버 · 블로그 · '줄눈'"(경로 · 세부), 저장은 `IntakeEventEntity.inflowSource`, 내 기록 카드는 `StatsInflowCard` | 화면·VM 에서 유입경로 문자를 직접 `split`/`groupBy`, 세부 집계를 화면마다 새로 |
| 저장한 말(문구·손님 FAQ 통합) — 공개 토글·질문/답·사진 / 입력칸에 글 넣기 | 저장은 `data/repository/MessageTemplateRepository.kt`·`TemplateAttachmentRepository.kt`, 공개분은 `observePublic()` → `ai/FaqPublishRepository.kt`. 편집은 `presentation/screen/template/TemplateEditScreen.kt` 한 곳. 기존 대표질문은 `data/repository/RepQuestionTemplateMerge.kt`에서 비공개로 1회 복사하고 원본은 백업 보존. 질문 규칙·강조 제거는 `domain/faq/RepQuestionRules.kt`(`QUESTION_MAX`=28), 사진 창고는 `util/TemplatePhotoStore`, 문자 삽입은 `domain/ui/ComposerInsert.append(input, piece)` 재사용 | 공개 토글 기본 켜기, 발행에 비공개 문구 포함, 원본 `rep_questions` 또는 그 사진 삭제, 대표질문 전용 폼에 새 데이터 저장, 문자 삽입·사진 복사를 화면마다 다시 구현 |
| 문제 신고·진단·**강제종료(ANR·네이티브) 자동 캡처** 서버 전송 | `util/DiagnosticsReporter.kt` — 보내는 통로 한 곳(`postReport`→`/api/diagnostics/report`→💥상자). 강제종료 **감지**는 `util/CrashCatcher.lastAbnormalExit`(OS `ApplicationExitInfo` 읽기, ANR 이면 메인스레드 덤프까지), 예외 크래시는 `CrashCatcher.install`(UncaughtExceptionHandler). 앱 시작 때 `CallFollowCrmApplication` 이 둘 다 다음 켤 때 전송 | 화면·앱에서 `/api/diagnostics/report` 직접 호출, ANR 을 또 다른 데로 감지·전송, 크래시 핸들러 새로 달기 |
| 통화요약 '녹음 서버 전송 동의'를 **계정에 기억**(업뎃·재설치해도 토글 안 풀리게) | `util/CallSummaryConsentSync.kt` — `push`(동의/철회를 계정에 기록)·`restore`(앱 시작 때 서버에서 복원·기록 없고 로컬 동의면 backfill). 저장은 **기존 동의 인프라 그대로**(POST `/api/consent` · GET `/api/consent/status`, `doc_type="call_summary_upload"` — 서버 `_CONSENT_DOC_TYPES` 에도 같은 값). 동의 로컬 플래그는 `AppPreferences.callSummaryConsented` | 화면마다 `/api/consent` 직접 호출, 동의를 로컬 prefs 에만 두기(재설치 때 풀림 — 2026-11-27 사장님 "업뎃하면 통화요약 풀림") |

> **새 공용을 만들면 이 표에 한 줄 추가한다** — 안 적으면 **빌드가 실패한다**(12-H).
> 전체 목록(3곳 이상에서 쓰이는 24개)은 `tools/shared_baseline.txt` — **빌드가 직접 적는다.**

## 13. 🩺 AI 가 자주 치는 사고 — **우리 코드에서 센 것만** (2026-10-02 사장님 지시)

사장님이 자료 두 건을 주시며 *"우리한테 필요한 것만 쏙쏙 빼가자"*.
**그래서 받은 10가지를 전부 우리 코드에 돌려보고, 숫자가 나온 것만 남겼다.**
안 해당되는 걸 룰로 적으면 룰만 늘고 아무도 안 지킨다.

### 🔴 우리한테 **진짜** 해당되는 것 (숫자 있음)

**① 조용히 삼키기 — `runCatching` 935곳 중 587곳이 결과를 아예 안 본다**
그중엔 **사장님이 손으로 적은 걸 저장하는 자리**가 섞여 있다
(예: `updateJobMemo` — 현장 메모가 저장에 실패해도 **화면은 아무 말도 안 한다**. 현관 비번이 그렇게 사라진다).
> **룰**: **사장님이 적은 것**(메모·금액·일정·사진·고객)을 저장하는 자리는 `runCatching` 으로 덮지 않는다.
> 실패하면 **화면에 말한다**(스낵바/토스트). 조용히 넘길 수 있는 건 **지워도 되는 것**(임시파일·캐시)뿐.

**② UI 만 막고 서버는 안 막기**
오늘(2026-10-02) 실제로 그랬다 — 지난 날짜 협업 수락을 **앱에서만** 막았다.
옛 버전을 쓰는 사람은 그대로 통과했다. 서버에도 넣고서야 진짜로 막혔다.
(묵은 빚도 같다: 번호만 대면 협업·잔금이 나오는 **무인증 조회**가 아직 있다)
> **룰**: 막는 것은 **서버가 최종 결정권자**다. 앱의 막음은 **미리 알려주는 친절**일 뿐.
> 둘 다 넣고, **끝까지 쏴서 확인**한다(409 가 실제로 오는지).

**③ 연타·순서 꼬임**
실제 사고: 통화 기록이 두 번 꽂혀 **통화 카드가 중복**으로 떴다 → `Mutex` 로 막았다(지금 9곳).
> **룰**: 같은 걸 두 번 눌러서 두 줄이 생길 수 있는 자리(저장·발송·완료·수락)는
> **막은 뒤에** 끝낸다. "빨리 누를 리 없다" 는 가정 금지.

**④ 같은 뜻 칸이 두 군데 (데이터 모양 흩어짐)**
`customers.totalAmount/depositAmount/balanceAmount` 와 `jobs.*` 가 **같은 이름으로 둘** 있다.
2026-09-17 에 일정만 jobs 로 옮기고 **돈을 안 옮겨 잘못된 미수 알람**이 떴다.
> **룰**: 칸을 새로 만들기 전에 **같은 뜻의 칸이 이미 있나** 본다.
> 둘을 유지해야 하면 **누가 진짜(SoT)인지 주석에 적고**, 미러링은 **한 곳**에서만 한다.

### ⚪ 받았지만 **우리한텐 해당 안 됨** (세어보고 뺌)
| 항목 | 우리 실측 |
|---|---|
| 리소스 치우기 누락 | 등록/해제 짝이 맞음. 해제 없는 3곳은 `CallFollowCrmApplication`(앱 수명 = 관찰 수명) |
| 환각 패키지 설치 | 라이브러리를 거의 안 늘림(3개월 14커밋, 전부 버전 고정) |
| null/타입 시한폭탄 | 코틀린이 컴파일에서 잡음. 대신 `?: 기본값` 으로 덮는 건 ①과 같은 문제로 본다 |
| 파괴적 시그니처 변경 | 코틀린 컴파일러가 호출부를 전부 잡아줌. 우리 사고는 시그니처가 아니라 **두 벌**이었다(§12) |
| 매직 넘버·설정 흩어짐 | **이미 재고 있다**(style_guard 2804 / 기준선 2934). 단 서버 주소를 손으로 적은 곳 **4곳** 남음 → `AppConfig.BASE_URL` 로 |

### 🧪 끝내기 전에 한 번 찔러보기 (사장님 제안 — 그대로 채택)
작업을 끝냈다고 말하기 전에 **스스로** 묻는다:
> *"여기에 **느린 네트워크 · 빈 값 · 연타**가 오면 어떻게 되나?"*

세 가지 중 하나라도 답이 "모르겠다" 면 **아직 안 끝난 것**이다.

## 🔒 완료된 파일 (절대 수정 금지)

**지금은 비어 있다.**

> 2026-10-02 Fable 점검: 여기 `HomeFragment.kt`·`CustomerDetailActivity.kt` 두 줄이 적혀 있었는데
> **이 repo 역사에 한 번도 없던 파일**이었다(`git log --all` 0건). 우리 앱은 Compose 라
> 실제 파일은 `HomeScreen.kt`·`CustomerDetailScreen.kt` 이고, 둘은 **지금도 매일 고친다.**
> 없는 방에 「들어가지 마시오」를 붙여둔 셈이라 지웠다.
>
> 여기에 적을 땐 **실제 경로를 `ls` 로 확인하고**, **왜 잠그는지** 한 줄을 같이 적는다.
