// Stand-in for the Tauri API with demo data, so the pages can be rendered in a
// plain browser for screenshots. Loaded before the page script by make.py.
// The URL hash selects the scenario, see SCENARIOS at the bottom.
;(() => {
  const ALL = '*'
  // Catalog language and dates follow the browser; keep the demo in English.
  Object.defineProperty(navigator, 'language', { get: () => 'en-US' })
  const now = Date.now()
  const accounts = [
    { id: 'acc-gmail', label: 'Gmail', server: 'imap.gmail.com', port: 993, security: 'ssl', allow_invalid_certs: false, user: 'alex.doe@gmail.com', smtp: { server: 'smtp.gmail.com', port: 465, security: 'ssl' }, mailbox: 'INBOX', tag: 'gmail' },
    { id: 'acc-work', label: 'Work', server: 'imap.example-corp.com', port: 993, security: 'ssl', allow_invalid_certs: false, user: 'a.doe@example-corp.com', smtp: { server: 'smtp.example-corp.com', port: 587, security: 'starttls' }, mailbox: 'INBOX', tag: 'work' },
    { id: 'acc-proton', label: 'Proton', server: '127.0.0.1', port: 1143, security: 'starttls', allow_invalid_certs: true, user: 'alex.doe@proton.me', mailbox: 'INBOX', tag: 'proton' },
  ]
  const statuses = [
    { account_id: 'acc-gmail', state: 'ok', message: 'Connected – watching INBOX', timestamp: now / 1000 - 3600 },
    { account_id: 'acc-work', state: 'ok', message: 'Mailbox checked – 1 new', timestamp: now / 1000 - 240 },
    { account_id: 'acc-proton', state: 'ok', message: 'Connected – watching INBOX', timestamp: now / 1000 - 3500 },
  ]
  const rule = (id, label, tags, r) => ({ id, label, tags, enabled: true, sender: '', subject: '', body: '', code_pattern: '[0-9]{4,8}', link_prefix: '', kind: 'code', ...r })
  let rules = [
    rule('github', 'GitHub (English)', [ALL], { sender: 'noreply@github.com', subject: '[GitHub] Please verify your device', body: 'Verification code: {code}', code_pattern: '[0-9]{6}', catalog: { app: 'github', lang: 'en' } }),
    rule('spotify', 'Spotify (English)', ['gmail'], { sender: '*@alerts.spotify.com', subject: '{code} * your Spotify login code', catalog: { app: 'spotify', lang: 'en' } }),
    rule('claude', 'Claude AI (English)', ['proton'], { kind: 'link', sender: '*mail.anthropic.com', subject: 'Secure link to log in to Claude.ai', link_prefix: 'https://claude.ai/magic-link', catalog: { app: 'claude-ai', lang: 'en' } }),
    rule('vpn', 'Company VPN', ['work'], { sender: 'security@example-corp.com', subject: 'Your VPN sign-in code is {code}', code_pattern: '[0-9]{6}' }),
  ]
  const ok = (stage, detail) => ({ stage, ok: true, detail })
  const fail = (stage, detail) => ({ stage, ok: false, detail })
  const mail = (seq, minutesAgo, account_id, from, subject, outcome, kind, value, traces) => {
    const acc = accounts.find(a => a.id === account_id)
    return { seq, timestamp: now - minutesAgo * 60000, account_id, account: acc.label, type: 'mail', uid: 1000 + seq,
             from, subject, outcome, kind, value, traces, timings: { headers: 84, body: kind === 'link' || outcome === 'partial' ? 212 : null, done: 230 } }
  }
  const log = [
    mail(1, 52, 'acc-gmail', 'Newsletter <news@shop.example>', 'Our autumn sale starts today', 'no_match', null, null,
      [{ rule: 'GitHub (English)', rule_id: 'github', stages: [fail('sender', 'does not match "noreply@github.com"')], value: null },
       { rule: 'Spotify (English)', rule_id: 'spotify', stages: [fail('sender', 'does not match "*@alerts.spotify.com"')], value: null }]),
    mail(2, 31, 'acc-proton', 'Anthropic <no-reply@mail.anthropic.com>', 'Secure link to log in to Claude.ai', 'found', 'link', 'https://claude.ai/magic-link',
      [{ rule: 'Claude AI (English)', rule_id: 'claude', stages: [ok('sender', 'matches "*mail.anthropic.com"'), ok('subject', 'matches "Secure link to log in to Claude.ai"'), ok('link', 'found link starting with "https://claude.ai/magic-link"')], value: 'https://claude.ai/magic-link' }]),
    mail(3, 12, 'acc-work', 'IT Security <security@example-corp.com>', 'Your VPN sign-in code is 731905', 'found', 'code', '731905',
      [{ rule: 'Company VPN', rule_id: 'vpn', stages: [ok('sender', 'matches "security@example-corp.com"'), ok('subject', 'matches "Your VPN sign-in code is {code}", code in subject')], value: '731905' }]),
    mail(4, 2, 'acc-gmail', 'GitHub <noreply@github.com>', '[GitHub] Please verify your device', 'found', 'code', '482913',
      [{ rule: 'GitHub (English)', rule_id: 'github', stages: [ok('sender', 'matches "noreply@github.com"'), ok('subject', 'matches "[GitHub] Please verify your device"'), ok('body', '"Verification code: {code}" found in the text')], value: '482913' }]),
  ]

  // Rough imitation of the backend rule test, good enough for the demo sample.
  function testRule({ rule: r, from, subject, body }) {
    const stages = [ok('sender', r.sender ? `matches "${r.sender}"` : 'any sender')]
    if (r.subject.includes('{code}')) {
      stages.push(ok('subject', `matches "${r.subject}", code in subject`))
      return { rule: r.label, rule_id: r.id, stages, value: (subject.match(/[0-9]{4,8}/) || [null])[0] }
    }
    stages.push(ok('subject', r.subject ? `matches "${r.subject}"` : 'any subject'))
    if (!body) return { rule: r.label, rule_id: r.id, stages, value: null }
    const raw = (body.match(/[0-9]{3} ?[0-9]{3}/) || [null])[0]
    const value = raw && raw.replace(/ /g, '')
    stages.push(r.kind === 'link' ? ok('link', `found link starting with "${r.link_prefix}"`) : ok('body', `"${r.body}" found in the text`))
    return { rule: r.label, rule_id: r.id, stages, value, spot: raw && { in_subject: false, raw, nth: 0 } }
  }

  // The Maillet window (app.html): mails in the inbox, tasks, a fresh code.
  const sec = minutesAgo => Math.floor(now / 1000) - minutesAgo * 60
  const accName = id => accounts.find(a => a.id === id).label
  let mid = 0
  const m = (minutesAgo, account_id, from_name, from_addr, subject, preview, o = {}) => ({
    id: `${account_id}:1:${++mid}`, account_id, account: accName(account_id), uid: mid, from_name, from_addr, subject, preview,
    date: sec(minutesAgo), has_attachments: !!o.att, seen: !!o.seen, flagged: !!o.kept, message_id: `<demo-${mid}@example>`,
    bulk: !!o.bulk, why: o.bulk ? o.why || 'newsletter' : null, unsubscribe: o.leave || null, in_reply_to: o.answers || null, references: [], to: o.to || [], invite: o.invite || null, findings: o.code ? [{ feature: 'otp', kind: 'code', value: o.code }] : [] })
  const inbox = [
    m(14, 'acc-work', 'Mira Hansen', 'mira.hansen@example-corp.com', 'Offer for the spring campaign – your feedback?', 'Hi Alex, attached is the revised offer. Could you look at the two open points before Friday?', { att: true }),
    m(38, 'acc-proton', 'Jonas Weber', 'jonas.weber@example.org', 'Harz weekend: who brings the stove?', 'Train is booked for 8:32. Ada has the map, I can bring the gas – we still need someone for the stove.'),
    m(71, 'acc-work', 'Sam Okafor', 'sam.okafor@example-corp.com', 'Release notes 2.4 – ready for review', 'Draft is in the shared folder. Two items still need a screenshot, the rest is done.', { seen: true }),
    m(55, 'acc-gmail', 'Northwind Outdoor', 'news@northwind.example', 'Our autumn sale starts today', '', { bulk: true, leave: { one_click: 'https://northwind.example/u', mail: null, web: 'https://northwind.example/u' } }),
    m(190, 'acc-work', 'Product Weekly', 'digest@productweekly.example', 'Five ideas for better onboarding', '', { bulk: true, seen: true, leave: { one_click: null, mail: null, web: 'https://productweekly.example/u' } }),
    m(260, 'acc-gmail', 'Parcel Service', 'noreply@parcel.example', 'Your parcel arrives tomorrow between 10 and 12', '', { bulk: true, why: 'noreply' }),
  ]
  const kept = [m(1500, 'acc-gmail', 'Lena Brandt', 'lena.brandt@example.org', 'Travel booking: Hamburg, 18–20 Nov', 'Hotel and train are booked; the invoice follows next week.', { kept: true, seen: true })]
  inbox.push(kept[0])
  const task = (status, minutesAgo, account_id, name, addr, subject, preview) => ({ status, mail: m(minutesAgo, account_id, name, addr, subject, preview, { seen: true }) })
  const tasks = [
    task('open', 300, 'acc-work', 'Mira Hansen', 'mira.hansen@example-corp.com', 'Contract draft: comments by Friday', 'Please check clauses 4 and 7, legal has added two notes.'),
    task('open', 1500, 'acc-work', 'Facility Team', 'facility@example-corp.com', 'New access card – pick up at reception', 'Your card is ready. Bring your ID.'),
    task('progress', 1600, 'acc-work', 'Sam Okafor', 'sam.okafor@example-corp.com', 'Budget sheet Q1 – numbers for marketing', 'I need the campaign figures to finish the sheet.'),
    task('progress', 4400, 'acc-gmail', 'Lena Brandt', 'lena.brandt@example.org', 'Workshop agenda, second draft', 'Changed the order of the sessions as discussed.'),
  ]
  // Mails of one's own: one waits for an answer, one has it, and an answer is half written.
  const sent = (minutesAgo, account_id, to, subject) => ({ ...m(minutesAgo, account_id, 'Alex Doe', accounts.find(a => a.id === account_id).user, subject, '', { to: [to], seen: true, kept: true }) })
  const waiting = [sent(3000, 'acc-work', 'legal@example-corp.com', 'Contract draft: is clause 7 final?'), sent(2900, 'acc-work', 'sam.okafor@example-corp.com', 'Release notes 2.4')]
  inbox.find(x => x.subject.startsWith('Release notes')).in_reply_to = waiting[1].message_id
  const drafts = [m(5, 'acc-work', 'Alex Doe', 'a.doe@example-corp.com', 'Re: Offer for the spring campaign', '', { to: ['mira.hansen@example-corp.com'], answers: inbox[0].message_id, seen: true })]
  const unread = id => inbox.filter(x => x.account_id === id && !x.seen).length
  const mailData = {
    accounts: accounts.map(a => ({ account_id: a.id, account: a.label, unread_total: unread(a.id), inbox_total: inbox.filter(x => x.account_id === a.id).length })),
    mails: inbox, kept, status: statuses.map(s => ({ account_id: s.account_id, state: s.state })),
  }
  const appStatus = {
    version: '0.7.1', accounts: accounts.map(a => ({ account_id: a.id, account: a.label, state: 'ok', unread: unread(a.id), timestamp: sec(1) })),
    api: { state: 'off', message: '' }, shortcut: { keys: 'Ctrl+Alt+M', error: null },
    actions: ['archive', 'keep', 'file', 'noise'], categories: [], window_form: 'popup', inbox_days: 7, mark_read_on_open: true, density: 'normal',
  }

  const commands = {
    get_i18n: () => ({ strings: window.__DEMO_I18N__ || {}, language: 'en', languages: [{ code: 'en', name: 'English' }] }),
    list_mails: () => mailData,
    search_mails: ({ query }) => new Promise(r => setTimeout(() => r({ more: false, errors: [], mails: query.words.includes('harz') ? [{ ...m(90000, 'acc-gmail', 'Lena Brandt', 'lena.brandt@example.org', 'Harz, last year: the photos', 'All pictures are in the folder.', { seen: true }), folder: 'Travel' }] : [] }), 300)),
    unsubscribe: ({ offer }) => offer.one_click || offer.mail ? { result: 'sent' } : { result: 'page', url: offer.web },
    list_tasks: () => tasks,
    known_addresses: () => [{ address: 'mira.hansen@example-corp.com', count: 9 }, { address: 'sam.okafor@example-corp.com', count: 6 }, { address: 'mike@weber-bau.example', count: 2 }, { address: 'info@miet-verein.example', count: 1 }],
    list_outgoing: () => accounts.map(a => ({ account_id: a.id, sent: 'Sent', drafts_folder: 'Drafts', drafts: drafts.filter(d => d.account_id === a.id), waiting: waiting.filter(w => w.account_id === a.id), followups: [waiting[0].message_id] })),
    get_mail: ({ id }) => ({ key: 'demo', text: `${inbox.find(x => x.id === id).preview}\n\nThanks!`, html: null, attachments: [], reply_to: [], remote_images: 0, code: null, invite: inbox.find(x => x.id === id).invite ? { method: 'request', title: 'Harz weekend', place: 'Central station, platform 4', organizer: 'Jonas Weber', start: { at: sec(-3000) }, end: { at: sec(-3090) }, repeats: null, more: 0 } : null }),
    open_invite: () => null,
    discard_draft: () => null,
    get_folder_mail: () => ({ key: 'demo', text: 'Hi, could you tell me whether this is final?\n\nThe draft is here: https://docs.example.com/offer/2026-12 (second tab).', html: null, attachments: [], reply_to: [], to: ['Alex Doe <alex.doe@example-corp.com>', 'Mira Hansen <mira.hansen@example-corp.com>'], cc: ['sam.okafor@example-corp.com'], remote_images: 0 }),
    unfile_mail: () => 'INBOX',
    has_tasqlet: () => true,
    mail_to_task: () => new Promise(r => setTimeout(r, 50)),
    take_wanted: () => location.hash.startsWith('#wanted') ? 'archived@example' : null,
    find_by_address: () => location.hash === '#wanted-gone' ? null : { ...m(9000, 'acc-work', 'Mira Hansen', 'mira.hansen@example-corp.com', 'Contract draft, final version', '', { seen: true }), folder: 'Archive' },
    get_autostart: () => false,
    start_answer: ({ subject, who, date, text, forward }) => ({ subject: `${forward ? 'Fwd' : 'Re'}: ${subject}`, body: `\n\nOn ${date}, ${who} wrote:\n${text.split('\n').map(l => `> ${l}`).join('\n')}\n` }),
    read_draft: () => ({ to: ['mira.hansen@example-corp.com'], cc: [], subject: 'Re: Offer for the spring campaign – your feedback?', body: 'Hi Mira,\n\nthe offer looks good. On the two open points:\n', in_reply_to: inbox[0].message_id, references: [], richer: false }),
    save_draft: () => '<draft@example>',
    send_mail: () => ({ wait: 10, draft: '<draft@example>' }),
    cancel_send: () => true,
    list_mailboxes: () => {
      const f = (path, name, role, extra = {}) => ({ path, delimiter: '/', role, name, label: name, parent: null, selectable: true, ...extra })
      const own = (path, parent, color) => ({ ...f(path, path.split('/').pop(), null), label: path.replace(/\//g, ' › '), parent, color })
      const std = pre => [f('INBOX', 'Inbox', 'inbox'), f(pre + 'Drafts', 'Drafts', 'drafts', { count: 2 }), f(pre + 'Sent', 'Sent', 'sent'), f(pre + 'Archive', 'Archive', 'archive'), f(pre + 'Spam', 'Spam', 'junk'), f(pre + 'Trash', 'Trash', 'trash')]
      return [
        { account_id: 'acc-gmail', account: 'Gmail', mailbox: 'INBOX', error: null, folders: [...std('[Gmail]/'), own('Travel', null, '#3b82f6'), own('Receipts', null, '#10b981')] },
        { account_id: 'acc-work', account: 'Work', mailbox: 'INBOX', error: null, folders: [...std(''), own('Projects', null), own('Projects/Atlas', 'Projects', '#f59e0b'), own('Projects/Orion', 'Projects'), own('Contracts', null)] },
        { account_id: 'acc-proton', account: 'Proton', mailbox: 'INBOX', error: null, folders: std('') },
      ]
    },
    list_inbox: ({ accountId, role, folder }) => ({
      mails: (role || folder ? drafts : inbox).filter(x => !accountId || x.account_id === accountId), has_older: false, errors: [],
      folders: role ? Object.fromEntries(accounts.map(a => [a.id, 'Drafts'])) : {},
    }),
    glance_folders: () => accounts.flatMap((a, i) => {
      const pre = a.id === 'acc-gmail' ? '[Gmail]/' : '', mail = (ago, name, addr, subject, to = []) => ({ ...m(ago, a.id, name, addr, subject, '', { to, seen: true }) })
      const g = (path, count, unread, recent, latest) => ({ account_id: a.id, path: pre + path, count, unread, recent, latest })
      return [
        g('Drafts', [1, 2, 0][i], 0, 1, i < 2 ? [mail(50 + i * 900, 'Alex Doe', a.user, ['Photos from the lake', 'Re: Offer for the spring campaign'][i], [['lena.brandt@example.net'], ['mira.hansen@example-corp.com']][i])] : []),
        g('Sent', [812, 2304, 96][i], 0, [6, 21, 1][i], [mail(180 + i * 400, 'Alex Doe', a.user, ['Re: Dinner on Friday', 'Release notes 2.4', 'Train tickets'][i], [['jonas.weber@example.net'], ['sam.okafor@example-corp.com'], ['lena.brandt@example.net']][i])]),
        g('Spam', [14, 3, 0][i], [9, 3, 0][i], [11, 2, 0][i], i < 2 ? [mail(90 + i * 700, ['Prize Center', 'Invoice Desk'][i], 'x@spam.example', ['You have been selected', 'Open invoice 88213'][i])] : []),
        g('Trash', [37, 120, 4][i], 0, [8, 12, 0][i], [mail(300 + i * 800, 'Shop News', 'news@shop.example', 'Only today: 20 % off')]),
        g('Archive', [5210, 8904, 310][i], 0, [31, 64, 2][i], [mail(60 + i * 500, 'Lena Brandt', 'lena.brandt@example.net', 'Workshop agenda')]),
      ]
    }),
    // Old inbox: 2 870 of 2 913 mails are older than the cutoff; the demo moves them in chunks of 700.
    old_scan: ({ days }) => ({ total: 2913, old: 2870, cutoff: Math.floor(now / 86400000) - days }),
    old_archive: (() => { let left = 2870; return ({ accountId }) => { const n = Math.min(700, left); left -= n; return new Promise(r => setTimeout(() => r({ moved: n, left, undo: { account_id: accountId, folder: 'Archive', message_ids: [] } }), 400)) } })(),
    old_choose: () => accounts,
    old_restore: () => 0,
    get_app_status: () => appStatus,
    get_accounts: () => accounts,
    list_providers: () => [],
    contacts_people: () => [{ name: 'Mira Hansen', address: 'mira.hansen@example-corp.com' }, { name: 'Milan Novak', address: 'milan@novak.example' }, { name: 'Sam Okafor', address: 'sam.okafor@example-corp.com' }],
    contacts_providers: () => [
      { id: 'mailbox-org', name: 'mailbox.org', domains: ['mailbox.org'], note: { de: 'Mit Zwei-Faktor-Anmeldung braucht Maillet ein eigenes Anwendungspasswort.', en: 'With two-factor sign-in, Maillet needs an app password of its own.' }, app_password_link: 'https://example.org/', docs_link: null },
      { id: 'posteo', name: 'Posteo', domains: ['posteo.de'], note: null, app_password_link: null, docs_link: 'https://example.org/' }],
    contacts_status: () => {
      const offer = { app: 'daylet', id: 'd1', name: 'mailbox.org', user: 'alex.doe@mailbox.org' }
      const account = { name: 'mailbox.org', provider: 'mailbox-org', user: 'alex.doe@mailbox.org', server: 'dav.mailbox.org' }
      const on = { account, state: 'ok', problem: null, people: 1284, read_at: now / 1000 - 540, missed: [], offers: [], newer: null }
      return { 'contacts-on': on, 'contacts-refused': { ...on, state: 'error', problem: 'unauthorized', newer: offer }, 'contacts-offer': { offers: [offer], missed: [] } }[location.hash.slice(1)] || { offers: [], missed: [] }
    },
    get_shared_status: () => ({ account: 'acc-gmail', label: 'alex.doe@gmail.com', missing: false, ids: { 'acc-gmail': 'm1', 'acc-work': 'm2', 'acc-proton': 'm3' } }),
    get_rules: () => rules,
    get_status: () => statuses,
    get_log: () => [...log],
    get_catalog: () => ({ catalog: window.__DEMO_CATALOG__, offline_reason: null }),
    get_api_settings: () => ({ token: 'demo-token', config: { enabled: false, port: 6870, allowed_links: [] }, status: { state: 'off', message: '' } }),
    get_app_info: () => ({ name: 'Maillet', tagline: 'your one-time password helper', version: '0.4.0' }),
    test_rule: testRule,
    test_rule_on_mail: args => ({ trace: testRule({ ...args, body: args.text }), earlier: window.__DEMO_EARLIER__ || null }),
    suggest_code_rule: ({ code }) => ({
      candidates: ['517 204', '88C-41X', '2026'], code: code || '517 204',
      rule: rule('', 'Acme Cloud', ['gmail'], { sender: '*@acme-cloud.example', subject: 'Your Acme Cloud sign-in code', body: 'Your code: {code}', code_pattern: '[0-9]{3}\\s?[0-9]{3}' }),
    }),
    save_rule: ({ rule: r }) => rules,
    get_last_code: () => location.pathname.endsWith('app.html') && location.hash === '#home'
      ? JSON.stringify({ code: '482913', kind: 'code', account: 'Gmail', rule: 'GitHub', timestamp: now / 1000 - 20 }) : null,
    // ?theme=dusk&style=stage tries a colour theme and style; without, the windows follow light/dark of the system
    get_appearance: () => { const q = new URLSearchParams(location.search); return q.get('theme') ? { theme: q.get('theme'), style: q.get('style') || 'calm' } : null },
  }

  const calls = (window.__DEMO_CALLS__ = []), listeners = {}
  window.__demoEmit = (name, payload) => (listeners[name] || []).forEach(cb => cb({ payload }))
  async function invoke(cmd, args = {}) {
    const fn = commands[cmd]
    calls.push([cmd, args])
    return fn ? fn(args) : null
  }

  window.__TAURI__ = {
    core: { invoke },
    event: { listen: async (name, cb) => { (listeners[name] ||= []).push(cb); if (name === 'show-code') window.__showCode = p => cb({ payload: p }) } },
  }

  const popup = (kind, code, account, rule, from, subject) =>
    ({ code, kind, account, account_id: 'x', uid: 1, mail_id: 'x:1:1', rule, from, subject })
  const SCENARIOS = {
    accounts: () => go('accounts'),
    contacts: async () => { await go('contacts'); const i = document.getElementById('ct-address'); i.value = 'alex.doe@mailbox.org'; ctTyped() },
    'contacts-other': async () => { await go('contacts'); document.getElementById('ct-address').value = 'alex@example.org'; ctTyped() },
    'contacts-offer': () => go('contacts'),
    'contacts-on': () => go('contacts'),
    'contacts-refused': () => go('contacts'),
    otp: () => go('otp'),
    rules: () => go('rules'),
    'rule-editor': async () => {
      go('rules')
      await openRule('github', { sample: { from: 'noreply@github.com', subject: '[GitHub] Please verify your device',
        body: 'Hey alex-doe!\n\nVerification code: 482913\n\nIf you did not attempt to sign in, change your password.' } })
    },
    catalog: () => go('catalog'),
    // The reader with an unrecognized code mail and the window "Create code rule".
    'rule-from-mail': async () => {
      const text = 'Hi Alex,\n\nSomeone signed in to your Acme Cloud account from Firefox on Linux on 2 December 2026.\n\nYour code: 517 204\n\nThe code expires in 10 minutes. Reference: 88C-41X'
      const html = text.split('\n\n').map((p, i) => i === 2 ? '<p style="font-size:18px">Your code: <b>517&nbsp;204</b></p>' : `<p>${p.replace('\n', '<br>')}</p>`).join('')
      S.open = { ...m(3, 'acc-gmail', 'Acme Cloud', 'security@acme-cloud.example', 'Your Acme Cloud sign-in code', '', { seen: true }) }
      S.content = { key: 'demo', text, html, attachments: [], remote_images: 0 }
      S.htmlMode = true
      renderReader()
      await openRulePane()
    },
    home: () => {},
    // The sender is a contact; and a stranger with the name of one.
    known: () => { document.querySelector('.mcard.focus').click() },
    lookalike: async () => { S.open = { ...m(9100, 'acc-gmail', 'Mira Hansen', 'mira.hansen@quick-pay.example', 'Kurze Bitte', '', { seen: true }) }; S.content = { key: 'demo', text: 'Hallo,\n\nkannst du mir bis heute Abend einen Gutschein besorgen? Ich erkläre es später.\n\nMira', html: null, attachments: [], remote_images: 0, to: [], cc: [] }; renderReader() },
    // A mail handed to Tasqlet: the message names it and offers the next step.
    'as-task': async () => { document.querySelector('.mcard.focus').click(); await new Promise(r => setTimeout(r, 300)); const b = document.querySelector('#reader [data-act=asTask]'); b.click(); b.click() },
    'as-task-menu': async () => { document.querySelector('.mcard.focus').click(); await new Promise(r => setTimeout(r, 300)); document.querySelector('#reader [data-act=readerMore]').click() },
    // Called with the address of an archived mail (mid:), and of one that is gone.
    wanted: () => {},
    'wanted-gone': () => {},
    // The question about the old inbox, and the inbox after "Leave and hide".
    tidy: () => openTidy('acc-work'),
    'tidy-busy': async () => { await openTidy('acc-work'); document.querySelector('[data-act=tidyDo][data-v=archive]').click() },
    // Everything decided today: the big check and the sentence.
    done: () => { S.prevBlick = 0; S.data = { ...S.data, mails: [], kept: [], accounts: S.data.accounts.map(a => ({ ...a, inbox_total: 0 })) }; bumpDecided(14) },
    // Only bulk mail left: the note, "clear all" and the quiet list (A43).
    aside: () => { S.codes = []; const mails = S.data.mails.filter(x => x.bulk || x.flagged); S.data = { ...S.data, mails, accounts: S.data.accounts.map(a => ({ ...a, inbox_total: mails.filter(x => x.account_id === a.account_id).length })) }; render() },
    // A folder of the mailboxes as a list by day, like on the phone.
    inbox: () => openInbox('*', ''),
    'folder-sent': () => openInbox('acc-work', 'Sent'),
    // A folder where anyone may delete: hovering a row shows the trash button (forced visible here).
    'folder-archive': async () => { document.getElementById('navBoxes').click(); await new Promise(r => setTimeout(r, 200)); openInbox('acc-work', 'Archive'); await new Promise(r => setTimeout(r, 300)); const r = document.querySelector('.nrow .nacts'); if (r) r.style.display = 'flex' },
    // A mail opened from the archive: recipients, a link in plain text, "To the inbox" and delete.
    'folder-mail': async () => { document.getElementById('navBoxes').click(); await new Promise(r => setTimeout(r, 200)); openInbox('acc-work', 'Archive'); await new Promise(r => setTimeout(r, 300)); const r = document.querySelector('.nrow[data-id]'); if (r) r.click() },
    general: () => go('general'),
    // Nothing kept and nothing waited for: only the title and the empty state in the middle.
    'kept-empty': async () => { document.getElementById('navKept').click(); await new Promise(r => setTimeout(r, 300)); S.data = { ...S.data, kept: [] }; S.tasks = []; S.out = []; render() },
    'old-hidden': () => { S.accounts = S.accounts.map(a => ({ ...a, old_before: Math.floor(now / 86400000) + 1 })); render() },
    compose: async () => { document.querySelector('.mcard.focus [data-act=reply]').click() },
    // Writing with two files attached, and a third being dragged over the window.
    'compose-files': async () => { document.querySelector('.mcard.focus [data-act=reply]').click(); await new Promise(r => setTimeout(r, 400)); addFiles([{ id: 'f1', name: 'Angebot Gartenhaus 2026.pdf', size: 482113 }, { id: 'f2', name: 'Grundriss-Erdgeschoss.png', size: 1873221 }]) },
    // Typing "mi" under To: the addresses written to before, most used first.
    'compose-suggest': async () => { document.querySelector('.mcard.focus [data-act=reply]').click(); await new Promise(r => setTimeout(r, 500)); const i = document.getElementById('cpTo'); i.value = 'mi'; i.focus(); i.dispatchEvent(new Event('input')); await new Promise(r => setTimeout(r, 400)) },
    'compose-drop': async () => { document.querySelector('.mcard.focus [data-act=reply]').click(); await new Promise(r => setTimeout(r, 400)); document.getElementById('cpDrop').hidden = false },
    kept: () => document.getElementById('navKept').click(),
    tasks: () => document.getElementById('navKept').click(),
    boxes: () => document.getElementById('navBoxes').click(),
    'boxes-work': async () => { document.getElementById('navBoxes').click(); await new Promise(r => setTimeout(r, 100)); document.querySelector('[data-act=boxAcc][data-acc=acc-work]').click() },
    log: async () => {
      go('log')
      await new Promise(r => setTimeout(r, 200))
      logOpen = 4
      renderLog()
    },
    code: () => window.__showCode(popup('code', '482913', 'Gmail', 'GitHub (English)', 'GitHub <noreply@github.com>', '[GitHub] Please verify your device')),
    link: () => window.__showCode(popup('link', 'https://claude.ai/magic-link#token', 'Proton', 'Claude AI (English)', 'Anthropic <no-reply@mail.anthropic.com>', 'Secure link to log in to Claude.ai')),
  }

  window.addEventListener('load', () => setTimeout(async () => {
    const run = SCENARIOS[location.hash.slice(1)]
    if (run) await run()
    // The settings page starts with go('accounts'); the scenario may switch away.
  }, 100))
})()
