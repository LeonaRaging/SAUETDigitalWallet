// Fixed-rate load test.
//   k6 run -e RATE=100 -e DURATION=10m load.js
// setup() creates USERS users (not measured), then k6 sends exactly RATE requests/second.
// Pass = p95 under 500 ms and under 1% failures (shown as ✓/✗ at the end of k6's summary).
//
// Options:
//   HOT=1        every transfer goes into ONE wallet (worst case for locking; shows I2)
//   HISTORY=200  give every user 200 past transactions before the test (long histories; shows I3)
//   FAULT=1      the bank breaks from minute 2 to minute 5 (50 % errors, 2 s slow); run with DURATION=7m (shows I4)
//   ABUSER_RATE=150  one extra user sends 150 req/s on top of RATE (shows I4 rate limiting)
//   SPIKE=1      RATE (default 50) for 2 min, SPIKE_RATE (default 300) for 1 min, RATE again for 3 min;
//                DURATION is ignored (shows I5 queue-based load leveling)
//
// Transfers may answer 202 (I5, queued): that counts as a correct answer and is counted in accepted_202.
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const API = `${__ENV.BASE_URL || 'http://localhost:8080'}/api/v1`;
const RATE = Number(__ENV.RATE || 100);
const USERS = Number(__ENV.USERS || 300);
const HOT = __ENV.HOT === '1';
const HISTORY = Number(__ENV.HISTORY || 0);
const FAULT = __ENV.FAULT === '1';
const ABUSER_RATE = Number(__ENV.ABUSER_RATE || 0);
const BANK = __ENV.BANK_URL || 'http://localhost:9090';
const DURATION = __ENV.DURATION || '10m';
const FAULT_FROM = 120, FAULT_TO = 300;   // seconds after the load starts
const SPIKE = __ENV.SPIKE === '1';
const SPIKE_RATE = Number(__ENV.SPIKE_RATE || 300);
const SPIKE_FROM = 120, SPIKE_TO = 180;   // seconds after the load starts
// Phase boundaries for the per-phase numbers (FAULT or SPIKE)
const PHASE_FROM = FAULT ? FAULT_FROM : SPIKE_FROM;
const PHASE_TO = FAULT ? FAULT_TO : SPIKE_TO;
const PHASES = ['before', FAULT ? 'fault' : 'spike', 'after'];

// What counts as a correct answer, per request type. Anything else = failure.
// 400 is accepted ONLY where it can be a real business answer ("insufficient balance");
// a 400 on a read or a top-up means the request was broken, so it fails the test.
const OK_ONLY = http.expectedStatuses(200);
const OK_OR_REJECTED = http.expectedStatuses(200, 400);
// Transfer: 200 = done (synchronous), 202 = accepted into the queue (I5), 400 = refused (insufficient balance)
const TRANSFER_OK = http.expectedStatuses(200, 202, 400);
// With FAULT=1 the bank is broken on purpose: 503 "bank unavailable" is then a correct answer
// for top-up and withdraw (the app refused cleanly). Timeouts and other errors still fail.
const OK_OR_BANK_DOWN = http.expectedStatuses(200, 503);
const OK_REJECTED_OR_BANK_DOWN = http.expectedStatuses(200, 400, 503);
const OK_OR_LIMITED = http.expectedStatuses(200, 429);
const conflicts = new Counter('conflicts_409');
const rejected = new Counter('rejected_400');
const bankDown = new Counter('bank_503');
const limited = new Counter('rate_limited_429');
const accepted = new Counter('accepted_202');

const OPS = ['balance', 'history', 'banks', 'transfer', 'topup', 'withdraw'];
const BASE = SPIKE ? Number(__ENV.RATE || 50) : RATE;
const scenarios = {
  load: SPIKE
    ? {
      executor: 'ramping-arrival-rate', startRate: BASE, timeUnit: '1s',
      preAllocatedVUs: 100, maxVUs: Math.max(300, SPIKE_RATE * 5),
      stages: [
        { duration: `${SPIKE_FROM}s`, target: BASE },
        { duration: '5s', target: SPIKE_RATE },                          // jump up
        { duration: `${SPIKE_TO - SPIKE_FROM - 10}s`, target: SPIKE_RATE },
        { duration: '5s', target: BASE },                                // back down
        { duration: '180s', target: BASE },
      ],
    }
    : {
      executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s',
      duration: DURATION, preAllocatedVUs: 50, maxVUs: Math.max(200, RATE * 3),
    },
};
// k6 only writes per-tag numbers to the summary file for tags named in a threshold,
// so these "always true" thresholds are there just to get those numbers saved.
const thresholds = {
  'http_req_duration{scenario:load}': ['p(95)<500'],
  'http_req_failed{scenario:load}': ['rate<0.01'],
};
const record = (tags) => {
  thresholds[`http_req_duration{${tags}}`] = ['max>=0'];
  thresholds[`http_req_failed{${tags}}`] = ['rate>=0'];
};
if (FAULT) {
  scenarios.bank_down = { executor: 'shared-iterations', vus: 1, iterations: 1, startTime: `${FAULT_FROM}s`, exec: 'breakBank' };
  scenarios.bank_up = { executor: 'shared-iterations', vus: 1, iterations: 1, startTime: `${FAULT_TO}s`, exec: 'fixBank' };
}
if (FAULT || SPIKE) {
  for (const phase of PHASES) {
    record(`scenario:load,phase:${phase}`);
    for (const op of OPS) record(`scenario:load,phase:${phase},name:${op}`);
  }
}
if (ABUSER_RATE) {
  scenarios.abuser = {
    executor: 'constant-arrival-rate', rate: ABUSER_RATE, timeUnit: '1s',
    duration: DURATION, preAllocatedVUs: 50, maxVUs: ABUSER_RATE * 3, exec: 'abuse',
  };
  record('scenario:abuser');
}

export const options = {
  scenarios,
  thresholds,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '20m',
  batch: 50,
  batchPerHost: 50,
};

const json = (token) => ({
  headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
  timeout: '10s',
});
const post = (path, body, token) => ['POST', `${API}${path}`, JSON.stringify(body), json(token)];

export function setup() {
  const run = Date.now().toString(36);
  const users = [];
  for (let start = 0; start < USERS; start += 25) {
    const names = [];
    for (let i = start; i < Math.min(USERS, start + 25); i++) names.push(`lt${run}_${i}`);
    http.batch(names.map((n) => post('/auth/register', { username: n, password: 'Passw0rd!', fullName: n, email: `${n}@test.vn` })));
    const tokens = http.batch(names.map((n) => post('/auth/login', { username: n, password: 'Passw0rd!' })))
      .map((r) => r.json('data.accessToken'));
    if (tokens.some((t) => !t)) throw new Error('seeding failed: could not log in (is the app running and the DB empty?)');
    const wallets = http.batch(tokens.map((t) => ['GET', `${API}/wallets/me`, null, json(t)]));
    const banks = http.batch(tokens.map((t, i) => post('/linked-banks',
      { bankCode: 'VCB', bankName: 'Vietcombank', accountNumber: `00112233${start + i}`, holderName: names[i] }, t)));
    tokens.forEach((token, i) => users.push({
      token, wallet: wallets[i].json('data.walletNumber'), bank: banks[i].json('data.id'),
    }));
    http.batch(users.slice(start).map((u) => post('/transactions/topup', { linkedBankAccountId: u.bank, amount: 10000000 }, u.token)));
  }
  // Past transactions: HISTORY small top-ups per user, sent 50 at a time.
  for (let h = 0; h < HISTORY; h++) {
    for (let start = 0; start < users.length; start += 50) {
      http.batch(users.slice(start, start + 50).map((u) => post('/transactions/topup', { linkedBankAccountId: u.bank, amount: 1000 }, u.token)));
    }
  }
  return users;
}

// Request mix (weights out of 100).
const MIX = [['balance', 30], ['history', 10], ['banks', 10], ['transfer', 35], ['topup', 10], ['withdraw', 5]];
const pick = (arr) => arr[Math.floor(Math.random() * arr.length)];
const amount = () => 1000 * (1 + Math.floor(Math.random() * 20)); // 1,000 - 20,000 VND

export default function (users) {
  let r = Math.random() * 100;
  const op = MIX.find(([, w]) => (r -= w) < 0)[0];
  // With HOT=1, users[0] is the hot wallet; with ABUSER_RATE, users[0] is the abuser. Either way it never sends here.
  const u = HOT || ABUSER_RATE ? users[1 + Math.floor(Math.random() * (users.length - 1))] : pick(users);
  const tags = { name: op };
  if (FAULT || SPIKE) {
    const t = (Date.now() - exec.scenario.startTime) / 1000;
    tags.phase = t < PHASE_FROM ? PHASES[0] : t < PHASE_TO ? PHASES[1] : PHASES[2];
  }
  const p = (expected) => ({ ...json(u.token), tags, responseCallback: expected });
  let res;
  if (op === 'balance') res = http.get(`${API}/wallets/me`, p(OK_ONLY));
  if (op === 'history') res = http.get(`${API}/transactions`, p(OK_ONLY));
  if (op === 'banks') res = http.get(`${API}/linked-banks`, p(OK_ONLY));
  if (op === 'transfer') {
    const to = HOT ? users[0] : pick(users.filter((x) => x !== u));
    res = http.post(`${API}/transactions/transfer`, JSON.stringify({ targetWalletNumber: to.wallet, amount: amount() }), p(TRANSFER_OK));
  }
  if (op === 'topup') res = http.post(`${API}/transactions/topup`, JSON.stringify({ linkedBankAccountId: u.bank, amount: amount() }), p(FAULT ? OK_OR_BANK_DOWN : OK_ONLY));
  if (op === 'withdraw') res = http.post(`${API}/transactions/withdraw`, JSON.stringify({ linkedBankAccountId: u.bank, amount: amount() }), p(FAULT ? OK_REJECTED_OR_BANK_DOWN : OK_OR_REJECTED));
  if (res.status === 409) conflicts.add(1);
  if (res.status === 400) rejected.add(1);
  if (res.status === 503) bankDown.add(1);
  if (res.status === 202) accepted.add(1);
}

// FAULT=1: switch the mock bank to broken, then back to healthy.
export function breakBank() { http.post(`${BANK}/admin?fail=0.5&delay_ms=2000`, null, { tags: { name: 'bank_admin' } }); }
export function fixBank() { http.post(`${BANK}/admin?fail=0&delay_ms=0`, null, { tags: { name: 'bank_admin' } }); }

// ABUSER_RATE: one user hammers the balance endpoint. 429 = the rate limiter did its job.
export function abuse(users) {
  const res = http.get(`${API}/wallets/me`, { ...json(users[0].token), tags: { name: 'abuse' }, responseCallback: OK_OR_LIMITED });
  if (res.status === 429) limited.add(1);
}
