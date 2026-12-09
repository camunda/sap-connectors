import { createHash } from 'node:crypto';
import { createReadStream, openAsBlob } from 'node:fs';
import { basename } from 'node:path';
import { pathToFileURL } from 'node:url';

export async function publishRelease({ repo, sha, tag, title, files, token, request = fetch }) {
  if (!/^[\w.-]+\/[\w.-]+$/.test(repo ?? '') ||
      !/^[0-9a-f]{40}$/.test(sha ?? '') ||
      !/^(odata|rfc)-\d+\.\d+\.\d+$/.test(tag ?? '') || !title || !files.length || !token) {
    throw new Error('Expected repository, commit SHA, numeric connector tag, title, assets and GH_TOKEN');
  }
  const expected = new Map();
  for (const path of files) {
    const name = basename(path);
    if (!/^[\w.-]+$/.test(name) || expected.has(name)) {
      throw new Error(`Invalid or duplicate release asset name: ${name}`);
    }
    const hash = createHash('sha256');
    for await (const chunk of createReadStream(path)) hash.update(chunk);
    expected.set(name, { path, digest: `sha256:${hash.digest('hex')}` });
  }

  const api = `https://api.github.com/repos/${repo}`;
  const releases = `${api}/releases`;
  async function call(url, { method = 'GET', json, file, missing = false } = {}) {
    const headers = {
      Accept: 'application/vnd.github+json',
      Authorization: `Bearer ${token}`,
      'X-GitHub-Api-Version': '2022-11-28',
    };
    if (json) headers['Content-Type'] = 'application/json';
    if (file) headers['Content-Type'] = 'application/octet-stream';
    const response = await request(url, {
      method, headers, redirect: 'error', signal: AbortSignal.timeout(300_000),
      body: file ? await openAsBlob(file) : json ? JSON.stringify(json) : undefined,
    });
    if (response.status === 404 && missing) return null;
    if (!response.ok) {
      throw new Error(`${method} ${url} failed (${response.status}): ${await response.text()}`);
    }
    return response.status === 204 ? null : response.json();
  }
  async function list(url) {
    const items = [];
    for (let page = 1; ; page++) {
      const batch = await call(`${url}?per_page=100&page=${page}`);
      items.push(...batch);
      if (batch.length < 100) return items;
    }
  }
  async function checkTag({ required = false } = {}) {
    const ref = await call(`${api}/git/ref/tags/${tag}`, { missing: true });
    if (ref ? ref.object.type !== 'commit' || ref.object.sha !== sha : required) {
      throw new Error(`Release tag ${tag} does not point to ${sha}`);
    }
  }
  function verifyAsset(name, asset) {
    if (asset?.state !== 'uploaded' || asset.digest !== expected.get(name).digest) {
      throw new Error(`Release asset ${name} is missing, incomplete, or has an unexpected SHA-256`);
    }
  }
  async function verifyAssets(assetsUrl) {
    const assets = await list(assetsUrl);
    for (const name of expected.keys()) verifyAsset(name, assets.find(asset => asset.name === name));
  }

  const matches = (await list(releases)).filter(release => release.tag_name === tag);
  if (matches.length > 1) throw new Error(`More than one release matches ${tag}; resolve before retrying`);
  let release = matches[0];
  if (release && !release.draft) {
    await checkTag({ required: true });
    await verifyAssets(`${releases}/${release.id}/assets`);
    return release.html_url;
  }

  await checkTag();
  release ??= await call(releases, {
    method: 'POST',
    json: { tag_name: tag, target_commitish: sha, name: title, body: title.replace(' ', ' Release '), draft: true },
  });
  if (!release.draft || release.target_commitish !== sha) {
    throw new Error(`Release ${tag} is not a draft for commit ${sha}`);
  }

  const assetsUrl = `${releases}/${release.id}/assets`;
  const assets = await list(assetsUrl);
  for (const asset of assets) {
    if (!expected.has(asset.name)) throw new Error(`Unexpected draft release asset: ${asset.name}`);
    // GitHub can leave an empty "starter" asset after an upload fails with 502.
    if (asset.state !== 'starter' || asset.size !== 0) verifyAsset(asset.name, asset);
  }
  for (const [name, { path }] of expected) {
    const asset = assets.find(asset => asset.name === name);
    if (asset?.state === 'uploaded') continue;
    if (asset) await call(`${releases}/assets/${asset.id}`, { method: 'DELETE' });
    const uploaded = await call(`https://uploads.github.com/repos/${repo}/releases/${release.id}/assets?name=${encodeURIComponent(name)}`, {
      method: 'POST', file: path,
    });
    verifyAsset(name, uploaded);
  }

  await verifyAssets(assetsUrl);
  await checkTag();
  const published = await call(`${releases}/${release.id}`, { method: 'PATCH', json: { draft: false } });
  if (published.draft !== false || published.tag_name !== tag) {
    throw new Error(`Expected a published release for ${tag}`);
  }
  return published.html_url;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [tag, title, ...files] = process.argv.slice(2);
  try {
    const url = await publishRelease({
      tag, title, files, repo: process.env.GITHUB_REPOSITORY, sha: process.env.GITHUB_SHA,
      token: process.env.GH_TOKEN,
    });
    console.log(`Verified release: ${url}`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
