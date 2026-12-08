# Load test (v2)

| File | What it does |
|---|---|
| `load.js` | Creates users, then sends a **fixed rate** of mixed requests (balance, history, banks, transfer, top-up, withdraw). Pass = p95 < 500 ms and < 1 % failures. |
| `uc1.js` | UC1: the same transfer sent 20× at once with one `Idempotency-Key` must debit **once**. |
| `uc2.js` | UC2: two transfers at once that together exceed the balance — **at most one** may succeed. |
| `money_check.sql` | After a load test: no money created or lost, every balance matches its transactions, none negative. |
| `LoadTest.ipynb` | Kaggle notebook: runs every test for several versions in one session and prints them side by side. |

Run one test by hand (app running, fresh DB):

```bash
k6 run -e RATE=100 -e DURATION=10m load.js
k6 run uc1.js
k6 run uc2.js
mysql -uroot -D digitalwallet_db -t < money_check.sql
```

Settings for `load.js`: `RATE` (req/s, default 100), `DURATION` (default 10m), `USERS` (default 300),
`HOT=1` (every transfer goes into one wallet — worst case for locking), `HISTORY=200` (each user starts
with 200 past transactions — makes history reads heavy).

Status codes: 200 = success. 400 counts as a correct answer **only** on transfer and withdraw (e.g.
insufficient balance); a 400 anywhere else fails the test. 409 / 5xx / timeouts = failure. 409s and
400s are also counted separately (`conflicts_409`, `rejected_400`).

**I4 options for `load.js`:** `FAULT=1` (run with `DURATION=7m`) breaks the mock bank from minute 2 to
minute 5 (50 % errors, 2 s slow) and tags every request with `phase` = `before` / `fault` / `after`;
503 then counts as a correct answer on top-up and withdraw (`bank_503` counts them). `ABUSER_RATE=150`
adds one user sending 150 req/s; the normal users' numbers stay under `{scenario:load}`, the abuser's
under `{scenario:abuser}`, and its 429s are counted in `rate_limited_429`. `mock_bank.py` is the bank
(`python3 mock_bank.py`, port 9090).

**I5 options:** `SPIKE=1` runs 50 req/s for 2 min, `SPIKE_RATE` (default 300) req/s for 1 min, then 50 req/s
for 3 min, with `phase` = `before` / `spike` / `after`. A transfer answering `202` (queued) counts as correct
(`accepted_202`); `uc1.js` and `uc2.js` then poll `GET /transactions/{ref}/status` until the transfer is
COMPLETED or REJECTED before checking balances. The notebook waits for the RabbitMQ queues to empty after
every test and saves `<test>_queue.json`: how long each transfer waited in the queue and how long the queue
took to drain.

**Stress** = `load.js` at increasing `RATE` (the notebook runs 100 → 800). The highest rate that still
passes is the most load the version can sustain.

**On Kaggle:** set `VERSIONS` (name → branch + app settings, so one branch can run with a feature off
and on) and `TESTS`, Internet on,
Save & Run All. Every test runs once per version, back to back with alternating order, so all versions
get the same machine — Kaggle machines differ by up to ~50 % between sessions, so only compare
versions from the **same** session. The test files always come from `TESTS_FROM` (default `main`).
The app + MySQL are pinned to CPUs 0,2 and k6 to CPUs 1,3 (one physical core each).
Each version's results land in `<OUT>/<version>/`, plus `machine.txt` (CPU info and commits) and
`<test>_money.json` (money check) for each load test.
