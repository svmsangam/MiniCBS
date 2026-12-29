
import http from 'k6/http';
import { check, fail } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const SEED_COUNT = Number(__ENV.SEED_COUNT || 3);
const RUN_TAG = __ENV.RUN_TAG || `${Date.now()}`;

const DEPOSIT_AMOUNT = __ENV.DEPOSIT_AMOUNT || '1000.00';
const WITHDRAWAL_AMOUNT = __ENV.WITHDRAWAL_AMOUNT || '250.00';

export const options = {
    vus: 1,
    iterations: SEED_COUNT,
};

const headers = {
    'Content-Type': 'application/json',
};

function post(path, payload, description) {
    const response = http.post(
        `${BASE_URL}${path}`,
        JSON.stringify(payload),
        { headers }
    );

    const success = check(response, {
        [`${description}: HTTP 201`]: (r) => r.status === 201,
    });

    if (!success) {
        console.error(`${description} failed: ${response.status} ${response.body}`);
        fail(`${description} failed`);
    }

    const body = response.json();

    if (!body || !body.id) {
        fail(`${description}: response does not contain an ID`);
    }

    return body;
}

export default function () {
    const suffix = `${__VU}-${__ITER}-${RUN_TAG}`;

    // 1. Create customer
    const customer = post('/api/customers', {
        firstName: 'Alex',
        middleName: 'James',
        lastName: `Morgan${__ITER}`,
        address: 'Kathmandu, Nepal',
        email: `alex-${suffix}@example.com`,
        phoneNumber: null,
    }, 'Customer creation');

    // 2. Create savings account
    const account = post('/api/accounts', {
        customerId: customer.id,
        type: 'SAVINGS',
    }, 'Account creation');

    // 3. Deposit
    const deposit = post('/api/transactions/deposits', {
        accountId: account.id,
        amount: DEPOSIT_AMOUNT,
    }, 'Deposit');

    // 4. Withdrawal
    const withdrawal = post('/api/transactions/withdrawals', {
        accountId: account.id,
        amount: WITHDRAWAL_AMOUNT,
    }, 'Withdrawal');

    console.log(
        `Seeded customer=${customer.id}, account=${account.id}, ` +
        `deposit=${deposit.id}, withdrawal=${withdrawal.id}`
    );
}
