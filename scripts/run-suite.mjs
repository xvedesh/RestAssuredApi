#!/usr/bin/env node
// One command for the offline lane: start the sandbox (in-memory DB) on a free port, wait until it is ready,
// run the Maven/TestNG/Cucumber suite against it, check that the suite left no records behind, print a
// summary from the TestNG XML report, stop the server it started, and exit with a meaningful code.
//
//   node scripts/run-suite.mjs                         normal run (expected green)
//   node scripts/run-suite.mjs --fault delete-noop --expect-failure
//                                                       regression proof: the suite must FAIL on a seeded server fault
//   node scripts/run-suite.mjs --drift account-balance-string
//                                                       seeded response drift: exits 1 and prints every contract
//                                                       violation (method, path template, expected vs actual)
//   node scripts/run-suite.mjs --drift account-balance-string --expect-drift
//                                                       CI form of the same run: exit 0 only if the suite failed AND
//                                                       the contract filter reported the drift
//   options: --port <n> (default $PORT or 3200)  --seed <n>  --mvn "<extra maven args>"
//
// Exit codes: 0 success (or, with --expect-failure/--expect-drift, the expected failure was detected); 1 test
// failures / expectation not met; 2 infrastructure problem (port busy, server not ready, build error).
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import net from 'node:net';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = parseArgs(process.argv.slice(2));
const port = Number(args.port || process.env.PORT || 3200);
const baseUrl = `http://localhost:${port}`;
const seed = args.seed || process.env.TEST_SEED || '20261221';
const outDir = join(ROOT, 'target', 'run-suite');

function parseArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (!a.startsWith('--')) continue;
    const key = a.slice(2);
    const next = argv[i + 1];
    if (next === undefined || next.startsWith('--')) out[key] = true;
    else { out[key] = next; i++; }
  }
  return out;
}

function log(line) { console.log(`[run-suite] ${line}`); }

function portInUse(p) {
  return new Promise((res) => {
    const socket = net.connect({ port: p, host: '127.0.0.1' });
    socket.once('connect', () => { socket.destroy(); res(true); });
    socket.once('error', () => res(false));
  });
}

async function http(method, path, body, token) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const r = await fetch(baseUrl + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
  const text = await r.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* not JSON */ }
  return { status: r.status, json, text };
}

async function waitReady(timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const r = await http('POST', '/auth/login', { username: 'user1', password: 'password1' });
      if (r.status === 200 && r.json && r.json.accessToken) return r.json.accessToken;
    } catch { /* not listening yet */ }
    await new Promise((res) => setTimeout(res, 250));
  }
  return null;
}

async function recordCounts(token) {
  const counts = {};
  for (const c of ['clients', 'accounts', 'portfolios', 'transactions']) {
    const r = await http('GET', `/${c}`, null, token);
    counts[c] = Array.isArray(r.json) ? r.json.length : `HTTP ${r.status}`;
  }
  return counts;
}

function runMaven(extraArgs) {
  const mvnArgs = ['clean', 'test', `-DbaseURI=${baseUrl}`, `-Dtest.seed=${seed}`, ...extraArgs];
  const isWin = process.platform === 'win32';
  const cmd = isWin ? 'cmd.exe' : 'sh';
  // Absolute wrapper path: cmd.exe may not search the working directory (NoDefaultCurrentDirectoryInExePath).
  const cmdArgs = isWin ? ['/d', '/s', '/c', join(ROOT, 'mvnw.cmd'), ...mvnArgs] : [join(ROOT, 'mvnw'), ...mvnArgs];
  log(`maven: ${isWin ? 'mvnw.cmd' : './mvnw'} ${mvnArgs.join(' ')}`);
  return new Promise((res) => {
    const child = spawn(cmd, cmdArgs, { cwd: ROOT, stdio: ['ignore', 'pipe', 'pipe'], env: process.env });
    const chunks = [];
    const onData = (d) => { chunks.push(d); process.stdout.write(d); };
    child.stdout.on('data', onData);
    child.stderr.on('data', onData);
    child.on('close', (code) => res({ code, output: Buffer.concat(chunks).toString('utf8') }));
  });
}

/** Totals and failures from TestNG's XML report (runner output, not grep of logs). */
/** Distinct contract violations written by the contract filter (target/contract/violations.json). */
function readContractViolations() {
  const file = join(ROOT, 'target', 'contract', 'violations.json');
  if (!existsSync(file)) return null;
  return JSON.parse(readFileSync(file, 'utf8'));
}

function readContractCoverage() {
  const file = join(ROOT, 'target', 'contract', 'operation-coverage.json');
  if (!existsSync(file)) return null;
  return JSON.parse(readFileSync(file, 'utf8')).summary;
}

function readTestngResults() {
  const file = join(ROOT, 'target', 'surefire-reports', 'testng-results.xml');
  if (!existsSync(file)) return null;
  const xml = readFileSync(file, 'utf8');
  const attr = (name) => Number((xml.match(new RegExp(`<testng-results[^>]*\\s${name}="(\\d+)"`)) || [])[1] || 0);
  const failures = [];
  const re = /<test-method[^>]*status="FAIL"[^>]*>([\s\S]*?)<\/test-method>/g;
  let m;
  while ((m = re.exec(xml))) {
    const params = [...m[1].matchAll(/<value>\s*<!\[CDATA\[([\s\S]*?)\]\]>\s*<\/value>/g)].map((x) => x[1]);
    const message = (m[1].match(/<message>\s*<!\[CDATA\[([\s\S]*?)\]\]>/) || [])[1] || '';
    failures.push({ scenario: (params[0] || '').replace(/^"|"$/g, ''), message: message.trim() });
  }
  return { total: attr('total'), passed: attr('passed'), failed: attr('failed'), skipped: attr('skipped'), ignored: attr('ignored'), failures };
}

async function main() {
  if (await portInUse(port)) {
    log(`port ${port} is already in use; refusing to reuse or stop a server this script did not start.`);
    process.exit(2);
  }
  const env = { ...process.env, PORT: String(port), DB_MODE: 'memory' };
  delete env.SANDBOX_FAULT;
  delete env.CONTRACT_DRIFT;
  if (args.fault) env.SANDBOX_FAULT = String(args.fault);
  if (args.drift) env.CONTRACT_DRIFT = String(args.drift);
  const mode = args.fault ? `SANDBOX_FAULT=${args.fault}` : args.drift ? `CONTRACT_DRIFT=${args.drift}` : 'normal';
  log(`starting sandbox: node server/index.js PORT=${port} DB_MODE=memory (${mode})`);
  const serverOut = [];
  const server = spawn(process.execPath, ['index.js'], { cwd: join(ROOT, 'server'), env, stdio: ['ignore', 'pipe', 'pipe'] });
  server.stdout.on('data', (d) => serverOut.push(d));
  server.stderr.on('data', (d) => serverOut.push(d));
  let exitCode = 2;
  try {
    const token = await waitReady(30000);
    if (!token) {
      log('sandbox did not become ready within 30 s (POST /auth/login never answered 200).');
      return;
    }
    log(`sandbox ready at ${baseUrl} (pid ${server.pid})`);
    const before = await recordCounts(token);
    const extra = typeof args.mvn === 'string' ? args.mvn.split(/\s+/).filter(Boolean) : [];
    // Never summarize a stale report from an earlier run if this build fails before the tests.
    rmSync(join(ROOT, 'target', 'surefire-reports'), { recursive: true, force: true });
    rmSync(join(ROOT, 'target', 'contract'), { recursive: true, force: true });
    const maven = await runMaven(extra);
    const after = await recordCounts(await waitReady(5000));
    const results = readTestngResults();
    const violations = readContractViolations();
    const coverage = readContractCoverage();
    mkdirSync(outDir, { recursive: true });

    const leftovers = Object.keys(before).filter((k) => before[k] !== after[k]).map((k) => `${k}: ${before[k]} -> ${after[k]}`);
    const summary = { mode, baseUrl, seed, mavenExitCode: maven.code, results, contractCoverage: coverage,
      contractViolations: violations, recordCountsBefore: before, recordCountsAfter: after, leftovers };
    writeFileSync(join(outDir, 'summary.json'), JSON.stringify(summary, null, 2));
    writeFileSync(join(outDir, 'maven.log'), maven.output);

    console.log('\n================ run-suite summary ================');
    console.log(`mode            : ${mode}`);
    console.log(`sandbox         : ${baseUrl} (in-memory DB, started and stopped by this script)`);
    console.log(`seed            : ${seed}`);
    if (results) {
      console.log(`TestNG results  : total=${results.total} passed=${results.passed} failed=${results.failed} skipped=${results.skipped}`
        + ` ignored=${results.ignored}${results.ignored ? ' (excluded by the suite file, e.g. opt-in tests)' : ''}`);
      for (const f of results.failures.slice(0, 10)) {
        console.log(`  FAILED: ${f.scenario}\n          ${f.message.split('\n').slice(0, 4).join('\n          ')}`);
      }
    } else {
      console.log('TestNG results  : <missing target/surefire-reports/testng-results.xml - build did not reach the tests>');
    }
    if (coverage) {
      console.log(`contract        : operations ${coverage.operationsExercised}/${coverage.operations}, documented responses `
        + `${coverage.documentedResponsesExercised}/${coverage.documentedResponses}, requests ${coverage.requests}, `
        + `outside spec ${coverage.requestsOutsideSpec}, violations ${coverage.contractViolations}`);
    } else {
      console.log('contract        : <no target/contract report - contract validation disabled or build failed>');
    }
    if (violations && violations.length) {
      console.log(`contract violations (${violations.length} distinct):`);
      for (const v of violations) {
        console.log(`  ${v.method} ${v.path} (${v.operationId}) -> HTTP ${v.status}  [${v.occurrences}x]`);
        for (const f of v.findings.slice(0, 4)) {
          console.log(`      ${f.pointer || '(response)'}: expected ${f.expected}, actual ${f.actual}`);
        }
        if (v.findings.length > 4) {
          console.log(`      ... ${v.findings.length - 4} more finding(s) in target/contract/violations.json`);
        }
      }
    }
    console.log(`leftover records: ${leftovers.length ? leftovers.join('; ') : 'none (every created record was cleaned up)'}`);
    console.log(`maven exit code : ${maven.code}`);

    const testsFailed = results && results.failed > 0;
    if (args['expect-drift']) {
      const reported = violations && violations.length > 0;
      if (maven.code !== 0 && testsFailed && reported) {
        console.log(`EXPECTED DRIFT DETECTED: ${results.failed} failing test(s), ${violations.length} distinct contract violation(s) under ${mode}`);
        exitCode = 0;
      } else {
        console.log(`EXPECTATION NOT MET: ${reported ? 'violations reported but the build did not fail' : 'no contract violation reported'} under ${mode}`);
        exitCode = 1;
      }
    } else if (args['expect-failure']) {
      const pattern = typeof args['expect-match'] === 'string' ? new RegExp(args['expect-match']) : null;
      const matched = !pattern || (results && results.failures.some((f) => pattern.test(f.message) || pattern.test(f.scenario)));
      if (maven.code !== 0 && testsFailed && matched) {
        console.log(`EXPECTED FAILURE DETECTED: ${results.failed} failing test(s) under ${mode}${pattern ? ` matching /${pattern.source}/` : ''}`);
        exitCode = 0;
      } else {
        console.log(`EXPECTATION NOT MET: the suite ${testsFailed ? 'failed, but not with the expected message' : 'did not fail'} under ${mode}`);
        exitCode = 1;
      }
    } else if (!results) {
      exitCode = 2;
    } else {
      exitCode = maven.code !== 0 || testsFailed || leftovers.length ? 1 : 0;
      console.log(exitCode === 0 ? 'RESULT: PASS' : 'RESULT: FAIL');
    }
  } finally {
    server.kill();
    mkdirSync(outDir, { recursive: true });
    writeFileSync(join(outDir, 'server.log'), Buffer.concat(serverOut).toString('utf8'));
    log(`sandbox stopped (pid ${server.pid})`);
    process.exitCode = exitCode;
  }
}

main().catch((e) => { console.error(e); process.exitCode = 2; });
