// UC2 — two transfers at the same moment whose total exceeds the balance: at most one may succeed.
//   k6 run uc2.js
// Each round sets the sender's balance to 1,000,000 and fires two transfers of 600,000 at once.
// Correct: exactly one succeeds and the balance drops by 600,000 once.
// The loser's status shows HOW it was stopped: 400 = "insufficient balance" (clean),
// 409 = lock conflict (money is safe, but the user just sees an error).
import http from 'k6/http';
import { sleep } from 'k6';
import { Counter } from 'k6/metrics';

const API = `${__ENV.BASE_URL || 'http://localhost:8080'}/api/v1`;
const ROUNDS = Number(__ENV.ROUNDS || 200);
const START = 1000000;
const AMOUNT = 600000;

const bothSucceeded = new Counter('both_succeeded');
const wrongBalance = new Counter('wrong_balance');
const loser400 = new Counter('loser_got_400');
const loser409 = new Counter('loser_got_409');
const loserRejected = new Counter('loser_rejected');   // I5: loser queued, then REJECTED
const stillPending = new Counter('still_pending');      // I5: not finished within 10 s

export const options = {
  scenarios: { uc2: { executor: 'shared-iterations', vus: 1, iterations: ROUNDS } },
  thresholds: { both_succeeded: ['count==0'], wrong_balance: ['count==0'] },
  batch: 2,
  batchPerHost: 2,
};

const json = (token) => ({ headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) } });

function newUser(name) {
  http.post(`${API}/auth/register`, JSON.stringify({ username: name, password: 'Passw0rd!', fullName: name, email: `${name}@test.vn` }), json());
  const token = http.post(`${API}/auth/login`, JSON.stringify({ username: name, password: 'Passw0rd!' }), json()).json('data.accessToken');
  const wallet = http.get(`${API}/wallets/me`, json(token)).json('data.walletNumber');
  const bank = http.post(`${API}/linked-banks`, JSON.stringify({ bankCode: 'VCB', bankName: 'Vietcombank', accountNumber: '0011223344', holderName: name }), json(token)).json('data.id');
  return { token, wallet, bank };
}

// I5: a transfer may answer 202 (queued). Wait until its status is no longer PENDING.
// Returns COMPLETED / REJECTED, or PENDING if it took more than 10 s. A 200 is COMPLETED, a 400 is REJECTED.
function finalState(res, token) {
  if (res.status === 200) return 'COMPLETED';
  if (res.status === 400) return 'REJECTED';
  if (res.status !== 202) return `HTTP_${res.status}`;
  const ref = res.json('data.referenceCode');
  for (let i = 0; i < 50; i++) {
    const state = http.get(`${API}/transactions/${ref}/status`, json(token)).json('data.state');
    if (state && state !== 'PENDING') return state;
    sleep(0.2);   // 5 polls/s: well under the 20 req/s per-user limit
  }
  return 'PENDING';
}

const balance = (u) => http.get(`${API}/wallets/me`, json(u.token)).json('data.balance');

export function setup() {
  const id = Date.now().toString(36);
  return { sender: newUser(`uc2a${id}`), receiver: newUser(`uc2b${id}`) };
}

export default function ({ sender, receiver }) {
  // Top the sender back up to exactly START (it only ever goes down in this test).
  const missing = START - balance(sender);
  if (missing > 0) {
    http.post(`${API}/transactions/topup`, JSON.stringify({ linkedBankAccountId: sender.bank, amount: missing }), json(sender.token));
  }
  const before = balance(sender);
  const body = JSON.stringify({ targetWalletNumber: receiver.wallet, amount: AMOUNT });
  const res = http.batch([1, 2].map(() => ['POST', `${API}/transactions/transfer`, body, json(sender.token)]));
  const states = res.map((r) => finalState(r, sender.token));
  const ok = states.filter((s) => s === 'COMPLETED').length;

  if (ok === 2) bothSucceeded.add(1);
  if (before - balance(sender) !== ok * AMOUNT) wrongBalance.add(1);
  res.forEach((r) => { if (r.status === 400) loser400.add(1); if (r.status === 409) loser409.add(1); });
  res.forEach((r, i) => { if (r.status === 202 && states[i] === 'REJECTED') loserRejected.add(1); });
  states.forEach((s) => { if (s === 'PENDING') stillPending.add(1); });
  // A round is ~5 requests from one user. Without a pause the test sends ~150 req/s from that user,
  // which I4's limit of 20 req/s per user rejects (429), and the balance reads then look wrong.
  sleep(0.5);
}
