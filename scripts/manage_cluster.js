#!/usr/bin/env node
/**
 * manage_cluster.js (CI version - channel & generation selection + provisioning)
 *
 * Steps:
 *   1. getOAuthToken
 *   2. selectChannelAndGeneration (includes parameter fetch + generation selection)
 *   3. createCluster (includes readiness polling)
 *   4. Report non-secret cluster metadata
 * Use -c <cluster_id> <prefix> to create a client in the job that needs it.
 */

const fs = require('fs');

// ---------------- Constants / Config ----------------
const BASE_HOSTNAME = process.env.BASE_HOSTNAME || 'ultrawombat.com';
const AUDIENCE = `api.cloud.${BASE_HOSTNAME}`;
const LOGIN_HOST = `login.cloud.${BASE_HOSTNAME}`;
const API_BASE_URL = `https://api.cloud.${BASE_HOSTNAME}`;
const CLUSTER_NAME = process.env.CLUSTER_NAME || 'SAP-CONNECTORS-E2E-CLUSTER';
const POLL_INTERVAL = parseInt(process.env.POLL_INTERVAL || '20');
const POLL_TIMEOUT = parseInt(process.env.POLL_TIMEOUT || '900'); // 15 minutes

// ---------------- Logging helpers ----------------
function log(...args) {
    console.log('[INFO]', ...args);
}

function ok(...args) {
    console.log('[OK]', ...args);
}

function warn(...args) {
    console.log('[WARN]', ...args);
}

function fail(...args) {
    console.error('[ERROR]', ...args);
    process.exit(1);
}

// Derived globals
const TOKEN_ISSUER = `https://${LOGIN_HOST}/oauth/token`;

// Write GitHub Actions outputs if GITHUB_OUTPUT is set
function writeGithubOutput(outputs) {
    const githubOutput = process.env.GITHUB_OUTPUT;
    if (!githubOutput) return;
    for (const [name, value] of Object.entries(outputs)) {
        if (typeof value !== 'string' || !value || /[\r\n]/.test(value)) {
            throw new Error(`Invalid GitHub output: ${name}`);
        }
    }
    fs.appendFileSync(githubOutput, Object.entries(outputs).map(([name, value]) => `${name}=${value}\n`).join(''));
}

function writeClientOutput({ clientId, clientSecret }) {
    if (!process.env.GITHUB_OUTPUT || typeof clientSecret !== 'string' || !clientSecret || /[\r\n]/.test(clientSecret)) {
        throw new Error('Client provisioning requires GITHUB_OUTPUT and a valid client secret');
    }
    console.log(`::add-mask::${clientSecret.replace(/%/g, '%25')}`);
    writeGithubOutput({ 'client-id': clientId, 'client-secret': clientSecret });
}

// ---------------- Step 1: OAuth Token ----------------
async function getOAuthToken() {
    log(`BASE_HOSTNAME=${BASE_HOSTNAME}`);
    log(`Authenticating against https://${LOGIN_HOST} (audience=${AUDIENCE})`);

    try {
        const response = await fetch(TOKEN_ISSUER, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({
                audience: AUDIENCE,
                grant_type: 'client_credentials',
                client_id: process.env.CONSOLE_CLIENT_ID,
                client_secret: process.env.CONSOLE_CLIENT_SECRET
            })
        });

        if (!response.ok) {
            fail(`Failed to obtain access token (${response.status})`);
        }

        const data = await response.json();
        if (!data.access_token) {
            fail(`Failed to obtain access token: No access_token in response`);
        }

        const accessToken = data.access_token;
        ok('Obtained access token');
        return accessToken;
    } catch (error) {
        fail(`Failed to obtain access token: ${error.message}`);
    }
}

// Step 2: Select Channel and Generation
async function selectChannelAndGeneration(accessToken) {
    log(`Fetching cluster parameters from ${API_BASE_URL}/clusters/parameters`);

    try {
        const response = await fetch(`${API_BASE_URL}/clusters/parameters`, {
            headers: {
                'Authorization': `Bearer ${accessToken}`,
                'Accept': 'application/json'
            }
        });

        if (!response.ok) {
            const errorText = await response.text();
            fail(`Failed to fetch cluster parameters (${response.status}): ${errorText}`);
        }

        const parametersJson = await response.json();
        if (!parametersJson.channels) {
            fail('Unexpected parameters response (no .channels)');
        }

        // Find Stable channel
        const channelJson = parametersJson.channels.find(channel => channel.name === 'Stable');
        if (!channelJson) {
            fail('Stable channel not present');
        }

        log(`Found Stable channel with UUID: ${channelJson.uuid}`);

        const desiredGeneration = process.env.CAMUNDA_DESIRED_GENERATION;

        // Find exact matches for the prefix and generation number
        const candidatesJson = channelJson.allowedGenerations.filter(gen => {
            const extractedGen = gen.name.replace(/Camunda /g, '').replace(/\+gen\d+$/, '');
            if (!extractedGen) return false;
            return extractedGen === desiredGeneration;
        });

        if (candidatesJson.length === 0) {
            fail(`No generations in Stable match '${desiredGeneration}'`);
        }

        if (candidatesJson.length > 1) {
            fail(`Multiple generations found matching '${desiredGeneration}': ${candidatesJson.map(g => g.name).join(', ')}`);
        }

        // Select the single matching generation
        const selected = candidatesJson[0];
        // Select plan and region
        if (!parametersJson.clusterPlanTypes || parametersJson.clusterPlanTypes.length === 0) {
            fail('No cluster plan types available');
        }

        const planJson = parametersJson.clusterPlanTypes[0];
        if (!parametersJson.regions || parametersJson.regions.length === 0) {
            fail('No regions available');
        }
        const regionJson = parametersJson.regions[0];

        return {
            channelName: channelJson.name,
            channelUuid: channelJson.uuid,
            genName: selected.name,
            genUuid : selected.uuid,
            candidatesJson,
            planUuid: planJson.uuid,
            planName: planJson.name,
            regionUuid: regionJson.uuid,
            regionName: regionJson.name
        };

    } catch (error) {
        fail(`Failed to select channel and generation: ${error.message}`);
    }
}

// Step 3: Create Cluster
async function createCluster(accessToken, selection) {
    const { channelName, channelUuid, genName, genUuid, planUuid, planName, regionName, regionUuid } = selection;
    log(`Creating cluster name='${CLUSTER_NAME}' plan='${planName}' region='${regionName}' channel='${channelName}' generation='${genName}'`);

    try {
        const response = await fetch(`${API_BASE_URL}/clusters`, {
            method: 'POST',
            headers: {
                'Authorization': `Bearer ${accessToken}`,
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({
                name: CLUSTER_NAME,
                planTypeId: planUuid,
                channelId: channelUuid,
                generationId: genUuid,
                regionId: regionUuid
            })
        });

        if (!response.ok) {
            const errorText = await response.text();
            fail(`Cluster creation failed (${response.status}): ${errorText}`);
        }

        const data = await response.json();
        if (!data.clusterId) {
            fail(`Cluster creation failed: No clusterId in response`);
        }

        const clusterId = data.clusterId;
        ok(`Cluster created id=${clusterId} (pending readiness)`);
        // Make the ID available to cleanup if readiness polling fails.
        writeGithubOutput({ 'cluster-id': clusterId });

        // Poll for readiness
        const startTime = Date.now();
        let clusterJson;
        while (true) {
            const clusterResponse = await fetch(`${API_BASE_URL}/clusters/${clusterId}`, {
                headers: {
                    'Authorization': `Bearer ${accessToken}`,
                    'Accept': 'application/json'
                }
            });

            if (!clusterResponse.ok) {
                const errorText = await clusterResponse.text();
                fail(`Failed to fetch cluster status (${clusterResponse.status}): ${errorText}`);
            }

            clusterJson = await clusterResponse.json();
            if (!clusterJson.status) {
                fail(`Malformed cluster status response: No status field`);
            }

            const readyState = clusterJson.status.ready;
            if (!readyState) {
                fail(`Malformed cluster status response: No ready field in status`);
            }

            log(`Cluster state: ${readyState}`);

            if (readyState === 'Healthy') {
                ok('Cluster is Healthy');
                break;
            }

            const now = Date.now();
            if (now - startTime > POLL_TIMEOUT * 1000) {
                fail(`Timeout waiting for cluster to become Healthy (last state=${readyState})`);
            }

            await new Promise(resolve => setTimeout(resolve, POLL_INTERVAL * 1000));
        }

        const finalPlanName = clusterJson.planType.name;
        const finalRegionName = clusterJson.region.name;
        const regionIdentifier = clusterJson.links.zeebe.split(".")[1];
        return {
            clusterId,
            clusterJson,
            finalPlanName,
            finalRegionName,
            regionIdentifier
        };

    } catch (error) {
        fail(`Failed to create cluster: ${error.message}`);
    }
}

// Step 4: Create Client
async function createClient(accessToken, clusterId, prefix) {
    try {
        const response = await fetch(`${API_BASE_URL}/clusters/${clusterId}/clients`, {
            method: 'POST',
            headers: {
                'Authorization': `Bearer ${accessToken}`,
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({
                clientName: `${prefix}-client-${process.env.GITHUB_RUN_ID || 'local'}-${process.env.GITHUB_RUN_ATTEMPT || '1'}`
            })
        });

        if (!response.ok) {
            fail(`Client creation failed (${response.status})`);
        }

        const data = await response.json();
        if (!data.clientId || !data.clientSecret) {
            fail(`Client creation failed: Missing clientId or clientSecret in response`);
        }

        const clientId = data.clientId;
        const clientSecret = data.clientSecret;
        ok(`Client created id=${clientId}`);

        return { clientId, clientSecret };

    } catch (error) {
        fail(`Failed to create client: ${error.message}`);
    }
}

// Delete cluster by ID
async function deleteCluster(accessToken, clusterId, wait = () => new Promise(resolve => setTimeout(resolve, 5000))) {
    log(`Deleting cluster id=${clusterId}`);
    const url = `${API_BASE_URL}/clusters/${encodeURIComponent(clusterId)}`;
    const headers = { 'Authorization': `Bearer ${accessToken}` };
    const response = await fetch(url, { method: 'DELETE', headers });
    if (!response.ok && response.status !== 404) {
        throw new Error(`Cluster deletion failed (${response.status})`);
    }
    for (let attempt = 0; attempt < 12; attempt++) {
        const status = await fetch(url, { headers });
        if (status.status === 404) return;
        if (!status.ok) throw new Error(`Cannot verify cluster deletion (${status.status})`);
        if (attempt < 11) await wait();
    }
    throw new Error(`Cluster ${clusterId} still exists after the deletion request`);
}

// Step 5: Print Summary
function printSummary(selection, clusterInfo) {
    const { channelName, channelUuid, genName, genUuid, candidatesJson } = selection;
    const { clusterId, finalPlanName, regionIdentifier } = clusterInfo;
    writeGithubOutput({
        'cluster-id': clusterId,
        'region-id': regionIdentifier,
        'base-domain': BASE_HOSTNAME
    });

    // Build final JSON
    const finalJson = {
        status: 'success',
        desiredPrefix: process.env.CAMUNDA_DESIRED_GENERATION,
        channel: {
            name: channelName,
            uuid: channelUuid
        },
        generation: {
            name: genName,
            uuid: genUuid
        },
        cluster: {
            id: clusterId,
            name: CLUSTER_NAME,
            plan: finalPlanName,
            region: selection.regionName,
            regionId: regionIdentifier
        },
        candidateGenerations: candidatesJson
    };

    console.log(JSON.stringify(finalJson, null, 2));
    ok('Cluster provisioning complete');
}

// Main function
async function main() {
    const args = process.argv.slice(2);
    const [mode, clusterId, prefix] = args;
    if (args.length && !((mode === '-c' && args.length === 3 && clusterId && prefix) ||
        (mode === '-d' && args.length === 2 && clusterId))) {
        fail('Usage: node manage_cluster.js [-c <cluster_id> <prefix> | -d <cluster_id>]');
    }

    function requireEnv(varName) {
        if (!process.env[varName]) {
            fail(`${varName} is required`);
        }
    }
    requireEnv('CONSOLE_CLIENT_ID');
    requireEnv('CONSOLE_CLIENT_SECRET');

    const accessToken = await getOAuthToken();

    // Check for deletion flag
    if (mode === '-d') {
        await deleteCluster(accessToken, clusterId);
        ok('Cluster deletion completed');
        return;
    }
    if (mode === '-c') {
        writeClientOutput(await createClient(accessToken, clusterId, prefix));
        return;
    }

    requireEnv('CAMUNDA_DESIRED_GENERATION');
    const selection = await selectChannelAndGeneration(accessToken);
    const clusterInfo = await createCluster(accessToken, selection);
    printSummary(selection, clusterInfo);
}

module.exports = { createClient, deleteCluster, printSummary, writeClientOutput };

// Run main function
if (require.main === module) {
    main().catch(error => {
        fail(`Unhandled error: ${error.message}`);
    });
}
