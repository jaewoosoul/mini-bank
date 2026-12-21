# 미니 은행 원장 시스템 설계서


## 개요

계좌·입출금·이체·일일 정산을 갖춘 작은 은행 백엔드를 만들고, 동시 요청·중복 요청·외부 장애 속에서도 돈이 틀리지 않는다는 것을 테스트 수치로 증명한다. 기능 수보다 정합성·안정성·추적성을 보여주는 것이 목표다.

| 구분 | 내용 |
| --- | --- |
| 포함 | 계좌 개설·조회, 입금·출금, 내부 이체, 타행 이체(가짜 외부 API), 원장 기록, 일일 정산 대사, 감사 로그, 개인정보 마스킹·암호화 |
| 제외 | 회원가입·로그인 화면, 프론트엔드, 실제 은행 연동, 대출·카드 상품, 클라우드 배포 |
| 선택 | 한국은행 ECOS 기준금리로 예금 이자를 계산하는 배치, 간단한 관리자 조회 화면 |

### 성공 기준

| 기준 | 측정 방법 |
| --- | --- |
| 같은 계좌 동시 출금 100건 후 잔액이 정확하다 | 멀티스레드 테스트, 성공 건수 × 금액 = 줄어든 잔액 |
| 같은 멱등키로 10번 동시 요청해도 거래는 1건이다 | 동시 중복 요청 테스트 |
| A→B, B→A 교차 이체에서 데드락이 없다 | 교차 이체 동시 실행 테스트 |
| 외부 API 실패·지연을 주입해도 대사 불일치가 0건이다 | 장애 주입 후 정산 배치 결과 |
| 동시성 전략별 처리량(TPS)과 실패율을 비교했다 | k6 부하 테스트 결과 표 |

## 기술 스택과 저장소 구조

공공·금융권에서 많이 쓰는 Spring 계열로 서버를 만들고, Python은 검증과 리포트에 쓴다. 처음부터 다 쓰지 말고 단계가 필요로 할 때 하나씩 더한다.

| 영역 | 선택 | 쓰기 시작하는 단계 | 고른 이유 |
| --- | --- | --- | --- |
| 언어·프레임워크 | Java 21, Spring Boot 3 | 1단계 | 공공기관 표준프레임워크가 Spring 기반 |
| DB | MySQL 8 (InnoDB) | 1단계 | 행 잠금(SELECT … FOR UPDATE)과 격리수준을 직접 다뤄 볼 수 있고 SQLD 지식과 이어짐 |
| 데이터 접근 | Spring Data JPA, 필요한 곳은 직접 쓴 SQL | 1단계 | 락·원자적 UPDATE를 비교하려면 SQL을 직접 쓸 줄 알아야 함 |
| 실행 환경 | Docker Compose (MySQL) | 1단계 | 누구나 같은 환경으로 띄워 결과를 재현 |
| 테스트 | JUnit 5, Testcontainers | 1단계 | 실제 MySQL로 동시성 테스트를 돌려야 결과가 믿을 만함 |
| 부하 측정 | k6 | 2단계 | 동시성 전략별 TPS·실패율 비교 |
| 외부 연동 | Spring RestClient + 타임아웃 설정 | 3단계 | 타행 이체 호출, 지연·실패 대응 |
| 배치 | Spring @Scheduled (여유 있으면 Spring Batch) | 4단계 | 일일 정산·대사 |
| 검증·리포트 | Python (pandas, matplotlib) | 2단계\~ | 대사 결과와 테스트 수치를 표·그래프로 |

### 저장소 구조

기능이 아니라 도메인 기준으로 패키지를 나눈다. 면접에서 "돈이 바뀌는 코드는 어디에 있나요?"에 폴더 하나로 답할 수 있게 하기 위해서다.

```
mini-bank/
├─ docker-compose.yml          # MySQL
├─ README.md                   # 요약·수치·흐름도·실행 방법
├─ docs/
│  ├─ erd.md                   # ERD (mermaid)
│  ├─ sequence/                # 이체·타행 이체 시퀀스 다이어그램
│  ├─ adr/                     # 설계 결정 기록 (ADR-001 금액 타입 …)
│  └─ results/                 # 동시성·부하·장애 테스트 결과 표
├─ src/main/java/.../
│  ├─ account/                 # 계좌 개설·조회·상태
│  ├─ ledger/                  # 원장 기록 (추가만 가능)
│  ├─ transfer/                # 내부 이체, 멱등키, 락 전략
│  ├─ external/                # 타행 이체 클라이언트, 상태 재조회
│  ├─ settlement/              # 일일 정산·대사 배치
│  ├─ audit/                   # 감사 로그
│  └─ common/                  # 오류 코드, 마스킹, 암호화
├─ src/test/java/.../
│  ├─ concurrency/             # 동시 출금·교차 이체·중복 요청 테스트
│  └─ fault/                   # 외부 장애 주입 테스트
├─ fake-bank/                  # 가짜 타행 API (지연·실패 비율 설정)
├─ load/                       # k6 스크립트
└─ tools/                      # Python 대사 리포트·그래프
```

## 데이터 모델과 설계 원칙

잔액은 계좌 테이블에 두되, 모든 돈의 움직임은 고칠 수 없는 원장에 남겨서 잔액을 언제든 원장으로 다시 계산할 수 있게 한다. 이것이 정산 대사와 장애 복구의 기준이 된다.

### 설계 원칙

1. **금액은 원 단위 정수(BIGINT)로 저장한다.** double은 0.1 같은 값을 정확히 표현하지 못해 합계가 틀어진다 (ADR-001).
2. **원장은 추가만 한다.** UPDATE·DELETE 없이, 잘못된 거래는 반대 방향 기록(정정 거래)으로 되돌린다 (ADR-002).
3. **거래 하나의 차변 합 = 대변 합.** 이체는 출금 기록과 입금 기록을 한 쌍으로 남긴다.
4. **계좌 잔액 = 그 계좌 원장의 (입금 합 − 출금 합).** 정산 배치가 매일 이 식을 확인한다.
5. **거래는 상태를 가진다.** 결과가 확정되기 전의 거래도 기록에 남아야 재조회·복구가 가능하다.

### 테이블

| 테이블 | 핵심 컬럼 | 제약·규칙 |
| --- | --- | --- |
| customer | id, name\_enc, phone\_enc, created\_at | 이름·전화번호는 AES-GCM으로 암호화해 저장 |
| account | id, account\_no, customer\_id, status, balance, daily\_out\_limit, version, created\_at, updated\_at | account\_no UNIQUE, status = ACTIVE·FROZEN·CLOSED, balance ≥ 0 (CHECK), version은 낙관적 락용 |
| transaction | id, tx\_id, idempotency\_key, request\_hash, type, from\_account\_id, to\_account\_id, amount, status, failure\_code, requested\_at, completed\_at | tx\_id·idempotency\_key UNIQUE, type = DEPOSIT·WITHDRAW·TRANSFER·EXTERNAL\_TRANSFER·REVERSAL, status = REQUESTED·PROCESSING·COMPLETED·FAILED·UNKNOWN·REVERSED |
| ledger\_entry | id, tx\_id, account\_id, direction, amount, balance\_after, entry\_type, created\_at | direction = DEBIT·CREDIT, amount > 0, 추가만 가능, (account\_id, created\_at) 인덱스 |
| external\_call | id, tx\_id, request\_id, attempt, result, http\_status, latency\_ms, called\_at | request\_id = 타행에 보내는 멱등키, 재시도마다 한 줄 |
| daily\_settlement | biz\_date, tx\_count, total\_debit, total\_credit, mismatch\_count, unknown\_count, status, run\_at | biz\_date PK, 다시 돌려도 같은 결과(재실행 안전) |
| settlement\_mismatch | biz\_date, account\_id, ledger\_balance, account\_balance, diff | 불일치 계좌만 기록 |
| audit\_log | id, actor, action, target\_type, target\_id, detail\_masked, created\_at | 추가만 가능, 앱 DB 계정에 UPDATE·DELETE 권한을 주지 않음 |

ERD는 `docs/erd.md`에 mermaid로 그려 저장소에 함께 둔다. 이 표의 테이블과 관계(account 1:N ledger\_entry, transaction 1:N ledger\_entry, transaction 1:N external\_call)를 그대로 옮기면 된다.

## API 설계

돈을 움직이는 요청(POST)은 모두 `Idempotency-Key` 헤더를 받는다. 응답에는 계좌번호를 마스킹해서 내보낸다(예: 110-\*\*\*-\*\*\*789).

| 메서드 | 경로 | 하는 일 | 단계 |
| --- | --- | --- | --- |
| POST | /accounts | 계좌 개설 | 1 |
| GET | /accounts/{accountNo} | 계좌·잔액 조회 (마스킹) | 1 |
| POST | /accounts/{accountNo}/deposits | 입금 | 1 |
| POST | /accounts/{accountNo}/withdrawals | 출금 | 1 |
| GET | /accounts/{accountNo}/ledger?from=&to= | 기간별 원장 조회 | 1 |
| POST | /transfers | 내부 이체 | 1 (멱등키는 2) |
| GET | /transfers/{txId} | 이체 결과 조회 | 1 |
| POST | /external-transfers | 타행 이체 요청 | 3 |
| GET | /external-transfers/{txId} | 타행 이체 상태 조회 | 3 |
| POST | /admin/settlements/{bizDate}/run | 정산 수동 재실행 | 4 |
| GET | /admin/settlements/{bizDate} | 정산·대사 결과 조회 | 4 |

### 오류 코드

| 코드 | HTTP | 언제 |
| --- | --- | --- |
| INSUFFICIENT\_BALANCE | 422 | 잔액 부족 |
| ACCOUNT\_NOT\_ACTIVE | 422 | 정지·해지 계좌 |
| DAILY\_LIMIT\_EXCEEDED | 422 | 1일 출금 한도 초과 |
| SAME\_ACCOUNT\_TRANSFER | 400 | 같은 계좌로 이체 |
| INVALID\_AMOUNT | 400 | 0원 이하 또는 1회 한도 초과 |
| IDEMPOTENCY\_KEY\_REUSED | 422 | 같은 멱등키에 다른 요청 내용 |
| REQUEST\_IN\_PROGRESS | 409 | 같은 멱등키 요청이 아직 처리 중 |
| LOCK\_TIMEOUT | 503 | 락을 기다리다 시간 초과 (다시 시도 가능) |

오류 응답은 `{code, message, txId}` 한 가지 형식으로 통일하고, 메시지에 개인정보를 넣지 않는다.

## 핵심 흐름 설계

돈이 바뀌는 지점은 모두 한 트랜잭션 안에서 잠금 → 검증 → 잔액 변경 → 원장 기록 순서로 처리하고, 외부 호출 중에는 DB 잠금을 잡지 않는다.

### 1. 내부 이체 처리 순서

1. **멱등키 확인**: `transaction` 행을 멱등키와 함께 PROCESSING으로 INSERT한다. UNIQUE 충돌이 나면 기존 거래를 보고 멱등성 규칙(아래 3번)대로 응답한다.
2. **두 계좌를 id 오름차순으로 잠근다** (`SELECT … FOR UPDATE`). A→B와 B→A가 동시에 와도 잠그는 순서가 같아서 데드락이 생기지 않는다.
3. **검증**: 계좌 상태, 잔액, 1일 출금 한도를 확인한다.
4. **잔액 변경**: 출금 계좌는 줄이고 입금 계좌는 늘린다.
5. **원장 기록**: DEBIT 1줄과 CREDIT 1줄을 `balance_after`와 함께 INSERT한다.
6. **마무리**: 거래를 COMPLETED로 바꾸고 감사 로그를 남긴 뒤 커밋한다.
7. 중간에 하나라도 실패하면 전부 롤백하고, 실패 사실은 별도 트랜잭션으로 FAILED 기록을 남긴다.

격리수준은 MySQL 기본값(REPEATABLE READ)을 유지하고 정합성은 행 잠금으로 지킨다. SERIALIZABLE은 처리량 비교 실험에만 쓴다.

### 2. 동시성 전략 실험

같은 테스트(잔액 50,000원 계좌에서 1,000원 출금 100건 동시 요청)를 네 가지 방식으로 돌려 비교한다. 정답은 성공 50건, 실패 50건, 최종 잔액 0원이다.

| 버전 | 방식 | 확인할 가설 | 기록할 지표 |
| --- | --- | --- | --- |
| v0 | 잠금 없이 읽고 계산해서 쓰기 | 갱신 손실로 잔액이 틀어진다 (재현용) | 잔액 오차, 성공 건수 |
| v1 | 비관적 락 (SELECT … FOR UPDATE) | 정합성은 맞고, 경합이 심할수록 대기가 길어진다 | TPS, p95 지연, 락 대기 |
| v2 | 낙관적 락 (@Version + 최대 3회 재시도) | 경합이 심하면 재시도와 실패가 늘어난다 | TPS, 재시도 수, 실패율 |
| v3 | 원자적 UPDATE (`balance = balance - ? WHERE id = ? AND balance >= ?`) | 단일 계좌 출금은 가장 빠르지만 원장 기록과 묶는 방법을 따로 설계해야 한다 | TPS, p95 지연 |

결과 수치는 미리 쓰지 않고 측정한 값만 `docs/results/`에 남긴다. 최종 선택과 이유는 ADR-003으로 기록한다.

### 3. 멱등성 규칙

| 같은 멱등키로 다시 온 요청 | 응답 |
| --- | --- |
| 요청 내용 같음, 기존 거래 완료 | 저장된 결과를 그대로 반환 (새 거래 없음) |
| 요청 내용 같음, 기존 거래 처리 중 | 409 REQUEST\_IN\_PROGRESS |
| 요청 내용 다름 (request\_hash 불일치) | 422 IDEMPOTENCY\_KEY\_REUSED |
| 기존 거래 실패 | 저장된 실패 결과 반환. 다시 하려면 새 키로 요청 |

### 4. 타행 이체와 상태 전이

1. **트랜잭션 1**: 출금, 원장 기록, 거래 PROCESSING을 커밋한다. 여기서 잠금이 끝난다.
2. **외부 호출**: 거래마다 만든 `request_id`를 함께 보낸다. 연결 1초, 응답 3초 타임아웃을 두고, 같은 `request_id`로 최대 2회 재시도한다. 재시도 간격은 점점 늘린다.
3. **성공 응답**이면 COMPLETED.
4. **명확한 실패 응답**이면 FAILED로 바꾸고 정정 거래(입금 원장)로 돈을 돌려준 뒤 REVERSED.
5. **응답이 없으면** UNKNOWN. 상대가 실제로는 처리했을 수 있으니 바로 환불하지 않는다. 스케줄러가 1분마다 `request_id`로 상태를 다시 조회해서 COMPLETED 또는 FAILED로 확정한다. 정해진 횟수 안에 확정하지 못하면 수동 확인 대상으로 감사 로그에 남긴다.

```mermaid
stateDiagram-v2
    [*] --> REQUESTED
    REQUESTED --> PROCESSING: 출금·원장 커밋
    PROCESSING --> COMPLETED: 성공 응답
    PROCESSING --> FAILED: 실패 응답
    PROCESSING --> UNKNOWN: 응답 없음
    UNKNOWN --> COMPLETED: 재조회 결과 성공
    UNKNOWN --> FAILED: 재조회 결과 실패
    FAILED --> REVERSED: 정정 거래(입금 원장)
    COMPLETED --> [*]
    REVERSED --> [*]
```

응답이 없을 때 바로 환불하지 않고 UNKNOWN에서 재조회로 확정하는 것이 두 번 송금되거나 돈이 사라지는 것을 막는 핵심이다.

가짜 타행 API(`fake-bank`)는 지연 시간, 실패율, 타임아웃 비율, 그리고 **처리는 했지만 응답을 주지 않는 모드**를 설정할 수 있게 만든다. 마지막 모드가 UNKNOWN 처리를 검증하는 핵심이다.

### 5. 일일 정산·대사 배치

매일 00:10에 전날 영업일을 대상으로 돈다.

1. 거래마다 차변 합과 대변 합이 같은지 확인한다.
2. 계좌마다 원장으로 계산한 잔액과 `account.balance`를 비교한다.
3. 아직 UNKNOWN·PROCESSING으로 남은 거래 수를 센다.
4. 결과를 `daily_settlement`와 `settlement_mismatch`에 기록한다. 같은 날짜를 다시 돌리면 그 날짜 결과를 지우고 새로 쓴다 (재실행 안전).
5. 불일치는 자동으로 고치지 않는다. 경고와 감사 로그를 남기고, 사람이 확인한 뒤 정정 거래로 바로잡는다.

계좌는 1,000개씩 나눠 처리해서 계좌가 많아져도 메모리를 일정하게 쓴다.

### 6. 보안·개인정보

- **마스킹**: 응답과 로그에서 계좌번호를 가린다. 로그는 Logback 패턴으로 한 번 더 걸러서 실수로 찍힌 값도 남지 않게 한다.
- **암호화**: 고객 이름·전화번호는 AES-GCM으로 암호화해 저장한다. 키는 환경변수로 넣고 저장소에는 절대 올리지 않는다 (`.env`는 `.gitignore`).
- **감사 로그**: 누가, 언제, 무엇을 바꿨는지 추가만 가능한 테이블에 남긴다. 앱용 DB 계정에는 이 테이블의 UPDATE·DELETE 권한을 주지 않는다.
- **입력 검증과 한도**: 금액 범위, 1회·1일 한도, 같은 계좌 이체 금지를 서버에서 검사한다.
- **인증**: 이번 범위에서는 요청 헤더의 `X-Actor-Id`로 단순화하고, README에 한계와 실제라면 무엇을 붙일지(예: Spring Security 기반 인증·인가)를 적는다.

## 테스트·증빙 계획

아래 7개 테스트의 결과가 포트폴리오의 숫자가 된다. 모두 Testcontainers의 실제 MySQL에서 돌리고, 결과는 `docs/results/`에 표로 남긴다.

| 테스트 | 시나리오 | 통과 기준 | 단계 |
| --- | --- | --- | --- |
| 동시 출금 | 잔액 50,000원 계좌에서 1,000원 출금 100건 동시 요청 | 성공 50, 실패 50, 최종 잔액 0원 (v0은 실패 재현) | 2 |
| 교차 이체 | A→B, B→A 이체를 50건씩 동시 실행 | 데드락 0건, 두 계좌 잔액 합계 그대로 | 2 |
| 동시 중복 요청 | 같은 멱등키로 이체 10건 동시 요청 | 거래 1건, 원장 2줄 | 2 |
| 부하 비교 | k6로 v1·v2·v3 각각 같은 부하 | TPS, p95 지연, 실패율 비교표와 그래프 | 2 |
| 장애 주입 | 타행 이체 500건, fake-bank 실패 20%, 응답 지연 10%, 처리 후 무응답 5% | 정산 대사 불일치 0건, UNKNOWN 전부 확정 | 3 |
| 정산 재실행 | 같은 영업일 정산을 두 번 실행 | 두 결과가 같음 | 4 |
| 개인정보 노출 | 전체 테스트 실행 후 로그에서 계좌번호·전화번호 패턴 검색 | 0건 | 4 |

장애 주입 비율은 테스트용으로 정한 값이며, 바꿔 가며 돌려도 대사 불일치가 0건인지가 핵심이다. 결과 표와 그래프는 Python 스크립트(`tools/`)로 만든다.

## 문서화와 면접 대비

설계 결정마다 "무엇을 비교했고 왜 골랐는지"를 ADR로 남기면, 그것이 경험기술서와 면접 답변의 원재료가 된다. 주차별 일정은 [준비 계획표](https://claude.ai/artifact/QY7yLNmUnbvsYMtjWz5R3N)의 '프로젝트 일정' 탭에 있다.

### README 구성

1. 한 줄 요약과 핵심 수치 (동시성·장애 테스트 결과)
2. 돈의 흐름도와 상태 전이도
3. 트러블슈팅 3개: 문제 → 원인 → 선택지 비교 → 결과
4. 테스트 증빙 링크와 실행 방법 (`docker compose up` 한 번으로)
5. 한계와 실제 서비스라면 더할 것 (인증, 이중화, 모니터링)

### ADR 목록

| 번호 | 결정 | 비교한 선택지 |
| --- | --- | --- |
| ADR-001 | 금액을 원 단위 BIGINT로 | double, DECIMAL |
| ADR-002 | 원장은 추가만, 정정 거래로 되돌리기 | 잔액만 저장, 원장 수정 허용 |
| ADR-003 | 동시성 전략 | 비관적 락, 낙관적 락, 원자적 UPDATE |
| ADR-004 | 응답 없는 타행 이체는 재조회 후 확정 | 즉시 환불, 무한 재시도 |
| ADR-005 | 정산은 지우고 다시 쓰기로 재실행 안전하게 | 누적 갱신, 재실행 금지 |

### 블로그 글 5편

1. 잔액 컬럼만으로는 왜 부족한가: 원장 설계
2. 동시 출금 100건, 잔액이 틀어지는 걸 직접 재현해 봤다
3. 비관적 락 vs 낙관적 락 vs 원자적 UPDATE, 측정해 보니
4. 타임아웃은 실패가 아니다: 결과 불명 이체 처리하기
5. 매일 밤 돈이 맞는지 스스로 확인하는 정산 배치

### 면접에서 받을 질문과 답의 근거

| 질문 | 답의 근거 |
| --- | --- |
| 왜 그 동시성 전략을 골랐나요? 트래픽이 10배가 되면요? | ADR-003과 부하 비교 결과 |
| 타임아웃이 났는데 상대 은행에서는 처리됐다면요? | ADR-004, 장애 주입 테스트 |
| 원장과 잔액이 안 맞는 게 발견되면 어떻게 하나요? | 정산 배치와 정정 거래 절차 |
| 데드락은 어떻게 막았나요? | 계좌 id 순서 잠금과 교차 이체 테스트 |
| 감사 로그를 왜 수정할 수 없게 만들었나요? | 추적성, DB 권한 분리 |
| 금액을 왜 double로 저장하지 않았나요? | ADR-001 |
