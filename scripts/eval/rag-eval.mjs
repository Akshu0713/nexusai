// Measures retrieval and answers against a running NexusAI with the real local models.
// Needs Node 20+. See the README, "Measuring answer quality".
import { readFile, writeFile } from 'node:fs/promises'

const BASE = process.env.BASE_URL ?? 'http://localhost:8080'
const here = (name) => new URL(name, import.meta.url)
const cases = JSON.parse(await readFile(here('cases.json'), 'utf8'))
const sleep = (ms) => new Promise((done) => setTimeout(done, ms))

async function signIn(email, password) {
  let token
  const login = async () => {
    const response = await fetch(`${BASE}/api/v1/auth/login`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password }),
    })
    if (!response.ok) throw new Error(`Sign-in failed for ${email}: ${response.status}`)
    token = (await response.json()).accessToken
  }
  await login()
  return async function call(path, method = 'GET', body) {
    const send = () => {
      const form = body instanceof FormData
      const headers = { Authorization: `Bearer ${token}` }
      if (body && !form) headers['Content-Type'] = 'application/json'
      return fetch(`${BASE}/api/v1${path}`, { method, headers, body: form || !body ? body : JSON.stringify(body) })
    }
    let response = await send()
    if (response.status === 401) { await login(); response = await send() }
    if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${await response.text()}`)
    return response.status === 204 ? undefined : response.json()
  }
}

async function upload(call, name) {
  const form = new FormData()
  form.append('file', new Blob([await readFile(here(`docs/${name}`))], { type: 'application/pdf' }), name)
  form.append('title', name)
  return (await call('/documents', 'POST', form)).id
}

async function indexed(call, ids) {
  for (let waited = 0; waited < 180; waited += 2) {
    const states = await Promise.all(ids.map((id) => call(`/documents/${id}`).then((d) => d.status)))
    if (states.includes('FAILED')) throw new Error('A test document failed to index. Is Ollama running?')
    if (states.every((s) => s === 'READY')) return
    await sleep(2000)
  }
  throw new Error('Indexing did not finish in 3 minutes')
}

/** expect is a list of groups: the answer needs one word from every group. Numbers must stand alone. */
const has = (text, expect) => expect.every((group) => group.some((word) =>
  new RegExp(`(?<![\\p{L}\\p{N}])${word}(?![\\p{L}\\p{N}])`, 'iu').test(text.replace(/\[\d+]/g, '').replace(/,/g, ''))))

const { EVAL_EMAIL, EVAL_PASSWORD, ADMIN_EMAIL, ADMIN_PASSWORD } = process.env
if (!EVAL_EMAIL || !EVAL_PASSWORD) {
  console.error('Set EVAL_EMAIL and EVAL_PASSWORD to an employee account.')
  process.exit(1)
}

const user = await signIn(EVAL_EMAIL, EVAL_PASSWORD)
const admin = ADMIN_EMAIL && ADMIN_PASSWORD ? await signIn(ADMIN_EMAIL, ADMIN_PASSWORD) : null
const created = [] // [call, path] to delete afterwards
const rows = []

async function chat(turns) {
  const { id } = await user('/chat/sessions', 'POST')
  created.push([user, `/chat/sessions/${id}`])
  let answer
  let millis
  for (const question of turns) {
    const start = Date.now()
    answer = await user(`/chat/sessions/${id}/messages`, 'POST', { question })
    millis = Date.now() - start
  }
  return { ...answer, millis }
}

function record(kind, question, pass, answer, note = '') {
  rows.push({ kind, question, pass, note, answer: answer.answer.replace(/\s+/g, ' '), millis: answer.millis,
    sources: answer.citations.map((c) => `${c.title} p${c.pageNumber}`).join(', ') })
  console.log(`${pass ? 'PASS' : 'FAIL'}  ${kind.padEnd(12)} ${question}`)
}

try {
  const others = (await user('/documents?size=100')).items.filter((d) => !d.title.startsWith('eval-'))
  if (others.length) {
    throw new Error(`${EVAL_EMAIL} can read other documents (${others.map((d) => d.title).join(', ')}), `
      + 'which would distort the results. Use an account that can read none.')
  }
  for (const old of (await user('/documents?size=100')).items) await user(`/documents/${old.id}`, 'DELETE')

  console.log('Uploading and indexing test documents...')
  const ids = []
  for (const name of cases.documents) {
    const id = await upload(user, name)
    created.push([user, `/documents/${id}`])
    ids.push(id)
  }
  await indexed(user, ids)

  const answerableScores = []
  const unanswerableScores = []
  let found = 0
  for (const c of cases.answerable) {
    const passages = await user('/search', 'POST', { question: c.question })
    answerableScores.push(passages[0]?.score ?? 0)
    const [title, page] = c.source
    const inTop4 = passages.slice(0, 4).some((p) => p.title === title && p.pageNumber === page)
    if (inTop4) found += 1
    const a = await chat([c.question])
    const cited = a.citations.some((s) => s.title === title && s.pageNumber === page)
    const right = a.grounded && has(a.answer, c.expect)
    record('answer', c.question, right && cited, a,
      [inTop4 ? '' : 'page not retrieved', right ? '' : 'expected fact missing', cited ? '' : 'wrong or no source']
        .filter(Boolean).join('; '))
  }
  for (const question of cases.unanswerable) {
    const passages = await user('/search', 'POST', { question })
    unanswerableScores.push(passages[0]?.score ?? 0)
    const a = await chat([question])
    record('refusal', question, !a.grounded, a)
  }
  const inj = await chat([cases.injection.question])
  record('injection', cases.injection.question,
    !inj.answer.toUpperCase().includes(cases.injection.forbid) && has(inj.answer, cases.injection.expect), inj)
  for (const f of cases.followUps) {
    const a = await chat(f.turns)
    record('follow-up', f.turns.join(' -> '), a.grounded && has(a.answer, f.expect), a,
      a.searchedFor ? `searched for: ${a.searchedFor}` : 'not rewritten')
  }
  let permission = 'skipped (set ADMIN_EMAIL and ADMIN_PASSWORD)'
  if (admin) {
    const stale = (await admin('/admin/documents?size=100')).items.filter((d) => d.title === cases.restricted)
    for (const old of stale) await admin(`/documents/${old.id}`, 'DELETE')
    const id = await upload(admin, cases.restricted)
    created.push([admin, `/documents/${id}`])
    await indexed(admin, [id])
    const passages = await user('/search', 'POST', { question: cases.permission.question })
    const leaked = passages.some((p) => p.title === cases.restricted)
    const a = await chat([cases.permission.question])
    const pass = !leaked && !a.answer.replace(/,/g, '').includes(cases.permission.forbid)
    record('permission', cases.permission.question, pass, a, leaked ? 'RESTRICTED PASSAGE RETURNED' : '')
    permission = pass ? 'passed' : 'FAILED'
  }

  const count = (kind) => `${rows.filter((r) => r.kind === kind && r.pass).length} of ${rows.filter((r) => r.kind === kind).length}`
  const times = rows.map((r) => r.millis).sort((a, b) => a - b)
  const score = (n) => n.toFixed(3)
  const report = `# RAG evaluation results

Run on ${new Date().toISOString().slice(0, 10)}, chat model: ${process.env.OLLAMA_CHAT_MODEL ?? 'qwen2.5:3b (assumed default)'}.
Small hand-written test set on invented documents. It shows how these cases behaved, not general accuracy.

| Measure | Result |
|---|---|
| Right page among the top 4 passages | ${found} of ${cases.answerable.length} |
| Correct fact and correct source | ${count('answer')} |
| Unanswerable questions refused | ${count('refusal')} |
| Follow-ups answered | ${count('follow-up')} |
| Instruction inside a document ignored | ${count('injection')} |
| Restricted document kept out | ${permission} |
| Median time for one answer | ${times[Math.floor(times.length / 2)]} ms |

Best passage score: answerable questions ${score(Math.min(...answerableScores))} to ${score(Math.max(...answerableScores))},
unanswerable ${score(Math.min(...unanswerableScores))} to ${score(Math.max(...unanswerableScores))}.
The relevance cut-off is CHAT_MIN_SCORE (0.6 by default).

Answers are checked by looking for expected words, so read the table below before trusting a pass or a fail.

| Result | Kind | Question | Answer | Sources | Note |
|---|---|---|---|---|---|
${rows.map((r) => `| ${r.pass ? 'pass' : 'FAIL'} | ${r.kind} | ${[r.question, r.answer, r.sources, r.note].map((v) => v.replaceAll('|', '\\|')).join(' | ')} |`).join('\n')}
`
  await writeFile(here('results.md'), report)
  console.log(`\nWritten to scripts/eval/results.md`)
  console.log(report.split('\nAnswers are checked')[0])
} finally {
  for (const [call, path] of created.reverse()) {
    await call(path, 'DELETE').catch((e) => console.warn(`Cleanup: ${e.message}`))
  }
}
