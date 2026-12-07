import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdtemp, unlink, rmdir, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { publishRelease } from './publish-github-release.mjs';

const repo = 'example/connectors';
const sha = 'a'.repeat(40);
const tag = 'rfc-8.10.6';
const releaseUrl = `https://github.com/${repo}/releases/tag/${tag}`;
const war = 'rfc-8.10.6.war';
const template = 'sap-rfc-connector.json';
const digest = data => `sha256:${createHash('sha256').update(data).digest('hex')}`;

async function setup(t) {
  const dir = await mkdtemp(join(tmpdir(), 'release-publisher-'));
  const files = [join(dir, war), join(dir, template)];
  await Promise.all([writeFile(files[0], 'verified war'), writeFile(files[1], 'verified template')]);
  t.after(async () => {
    await Promise.all(files.map(file => unlink(file)));
    await rmdir(dir);
  });

  const state = { writes: [], assets: new Map(), release: null, tagSha: null };
  const json = value => Response.json(value);
  const request = async (url, options) => {
    const { pathname, searchParams, hostname } = new URL(url);
    const path = pathname.replace(`/repos/${repo}`, '');
    const { method, body } = options;
    if (method !== 'GET') state.writes.push([method, path, searchParams.get('name')]);
    if (method === 'GET' && path === `/git/ref/tags/${tag}`) {
      return state.tagSha ? json({ object: { type: 'commit', sha: state.tagSha } }) : new Response(null, { status: 404 });
    }
    if (method === 'GET' && path === '/releases') return json(state.release ? [state.release] : []);
    if (method === 'POST' && path === '/releases') {
      assert.equal(state.release, null, 'create only one draft');
      state.release = { ...JSON.parse(body), id: 42, html_url: releaseUrl };
      assert.equal(state.release.draft, true, 'create as draft before uploads');
      return json(state.release);
    }
    if (method === 'GET' && path === '/releases/42/assets') return json([...state.assets.values()]);
    if (method === 'DELETE' && path.startsWith('/releases/assets/')) {
      const asset = [...state.assets.values()].find(item => path.endsWith(`/${item.id}`));
      assert.equal(asset?.state, 'starter');
      state.assets.delete(asset.name);
      return new Response(null, { status: 204 });
    }
    if (method === 'POST' && path === '/releases/42/assets') {
      assert.equal(hostname, 'uploads.github.com');
      assert.equal(state.release.draft, true);
      assert.equal(options.headers['Content-Type'], 'application/octet-stream');
      const name = searchParams.get('name');
      assert.equal(state.assets.has(name), false, 'do not re-upload an existing asset');
      if (name === state.failAsset) {
        state.assets.set(name, { name, id: 99, state: 'starter', size: 0 });
        return new Response('upstream timeout', { status: 502 });
      }
      const data = Buffer.from(await body.arrayBuffer());
      const asset = { name, id: 101 + state.assets.size, state: 'uploaded', size: data.length, digest: digest(data) };
      if (name === state.corruptAsset) asset.digest = digest('wrong bytes');
      state.assets.set(name, asset);
      return json(asset);
    }
    if (method === 'PATCH' && path === '/releases/42') {
      assert.deepEqual(JSON.parse(body), { draft: false });
      assert.deepEqual([...state.assets.keys()], [war, template]);
      state.release.draft = false;
      state.tagSha = sha;
      return json(state.release);
    }
    assert.fail(`Unexpected request: ${method} ${url}`);
  };
  return { state, publish: () => publishRelease({ repo, sha, tag, files, token: 'test-token', title: 'RFC 8.10.6', request }) };
}

test('resumes a partial draft after 502, then leaves the published release untouched', async t => {
  const { state, publish } = await setup(t);
  state.failAsset = template;
  await assert.rejects(publish(), /502/);
  assert.equal(state.release.draft, true);
  assert.equal(state.assets.get(war).digest, digest('verified war'));

  state.failAsset = undefined;
  state.writes.length = 0;
  assert.equal(await publish(), releaseUrl);
  assert.deepEqual(state.writes, [
    ['DELETE', '/releases/assets/99', null],
    ['POST', '/releases/42/assets', template],
    ['PATCH', '/releases/42', null],
  ]);
  state.writes.length = 0;
  assert.equal(await publish(), releaseUrl);
  assert.deepEqual(state.writes, []);
});

test('rejects a draft from a different commit without modifying it', async t => {
  const { state, publish } = await setup(t);
  state.release = { tag_name: tag, id: 42, target_commitish: 'b'.repeat(40), draft: true };
  await assert.rejects(publish(), /not a draft for commit/);
  assert.deepEqual(state.writes, []);
});

test('rejects an existing tag on the wrong commit before opening a draft', async t => {
  const { state, publish } = await setup(t);
  state.tagSha = 'b'.repeat(40);
  await assert.rejects(publish(), /does not point to/);
  assert.deepEqual(state.writes, []);
});

test('does not publish or overwrite a mismatched asset, even on retry', async t => {
  const { state, publish } = await setup(t);
  state.corruptAsset = war;
  await assert.rejects(publish(), /unexpected SHA-256/);
  assert.equal(state.release.draft, true);
  state.writes.length = 0;
  await assert.rejects(publish(), /unexpected SHA-256/);
  assert.deepEqual(state.writes, []);
});
