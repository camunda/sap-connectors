const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { test } = require('node:test');
const { deleteCluster, printSummary, writeClientOutput } = require('./manage_cluster');

function scratchFile(t, name) {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sap-rfc-test-'));
    const file = path.join(dir, name);
    t.after(() => {
        if (fs.existsSync(file)) fs.unlinkSync(file);
        fs.rmdirSync(dir);
    });
    return file;
}

test('cluster provisioning exports only non-secret job metadata', t => {
    const file = scratchFile(t, 'github-output');
    const previous = process.env.GITHUB_OUTPUT;
    process.env.GITHUB_OUTPUT = file;
    t.after(() => {
        if (previous === undefined) delete process.env.GITHUB_OUTPUT;
        else process.env.GITHUB_OUTPUT = previous;
    });
    t.mock.method(console, 'log', () => {});

    printSummary({}, { clusterId: 'cluster-a', regionIdentifier: 'region-a' });
    assert.deepEqual(fs.readFileSync(file, 'utf8').trim().split('\n').map(line => line.split('=')[0]), [
        'cluster-id', 'region-id', 'base-domain'
    ]);
});

test('client credentials are masked and exposed only to subsequent steps in the job', t => {
    const file = scratchFile(t, 'github-output');
    const previous = process.env.GITHUB_OUTPUT;
    process.env.GITHUB_OUTPUT = file;
    t.after(() => {
        if (previous === undefined) delete process.env.GITHUB_OUTPUT;
        else process.env.GITHUB_OUTPUT = previous;
    });
    const log = t.mock.method(console, 'log', () => {});
    writeClientOutput({ clientId: 'fake-client', clientSecret: 'fake%secret' });
    assert.deepEqual(log.mock.calls.map(call => call.arguments), [['::add-mask::fake%25secret']]);
    assert.equal(fs.readFileSync(file, 'utf8'), 'client-id=fake-client\nclient-secret=fake%secret\n');
    assert.throws(() => writeClientOutput({ clientId: 'fake-client', clientSecret: 'invalid\nvalue' }),
        /valid client secret/);
});

test('deletion polls until the cluster is absent', async t => {
    const status = [202, 200, 404];
    const fetch = t.mock.method(globalThis, 'fetch', async () => ({ status: status[0], ok: status.shift() < 300 }));
    t.mock.method(console, 'log', () => {});
    await deleteCluster('fake-token', 'cluster-a', async () => {});
    assert.deepEqual(fetch.mock.calls.map(call => call.arguments[1].method || 'GET'), ['DELETE', 'GET', 'GET']);
    assert.deepEqual(status, []);
});

for (const status of [401, 403, 429, 500]) {
    test(`deletion does not report success when verification returns ${status}`, async t => {
        t.mock.method(globalThis, 'fetch', async (url, options) => options.method === 'DELETE'
            ? { status: 202, ok: true } : { status, ok: false });
        t.mock.method(console, 'log', () => {});
        await assert.rejects(() => deleteCluster('fake-token', 'cluster-a'), /Cannot verify cluster deletion/);
    });
}

test('the CI descriptor keeps Cloud Foundry parameters unresolved', t => {
    const file = scratchFile(t, 'mtad.yaml');
    fs.copyFileSync(path.join(__dirname, '../rfc-connector/mtad.yaml.example'), file);
    execFileSync(process.execPath, [path.join(__dirname, 'replace_mtad_placeholders.js'), file, '8.10.7', 'pr-test']);
    const descriptor = fs.readFileSync(file, 'utf8');
    assert.match(descriptor, /ID: rfc-pr-test/);
    assert.match(descriptor, /target\/rfc-8\.10\.7\.war/);
    assert.match(descriptor, /CAMUNDA_CLIENT_AUTH_CLIENTSECRET: \$\{client-secret\}/);
    assert.match(descriptor, /CAMUNDA_CLIENT_AUTH_CLIENTID: \$\{client-id\}/);
    assert.doesNotMatch(descriptor, /<(?:app-version|deployment-name|client-secret)>/);
});
