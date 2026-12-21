// Test-only fault and drift injection for regression proofs. Loaded by index.js ONLY when SANDBOX_FAULT or
// CONTRACT_DRIFT is set; the normal suite, README commands, Docker and CI's normal lane set neither.
//
//   SANDBOX_FAULT=<name>[,<name>...]
//
// Each fault is a realistic server defect that a meaningful API suite must detect:
//   delete-noop             DELETE answers 200 {} but keeps the record
//   patch-lost-update       PATCH answers 200 with the merged body but does not persist it
//   auth-bypass-item-get    GET /<collection>/<id> is served without checking the token
//   expired-token-accepted  validly signed but expired tokens are accepted
//   list-filter-ignored     GET /<collection>?field=value ignores the filter and returns everything
//   amount-rounding         balance/amount values are silently rounded to whole units on write
//
//   CONTRACT_DRIFT=<name>[,<name>...]
//
// Each drift is a realistic, backward-incompatible change to the RESPONSE shape (the data is stored
// correctly; only what clients receive changes). The OpenAPI contract filter must report it with the
// method, path template and expected vs actual value:
//   account-balance-string      accounts: "balance" serialized as a string ("1500.00") instead of a number
//   client-email-renamed        clients: "email" renamed to "emailAddress"
//   transaction-create-200      POST /transactions answers 200 instead of the documented 201
//   portfolio-content-type-text portfolios: JSON body sent with Content-Type text/plain
const jwt = require('jsonwebtoken');

const FAULTS = [
  'delete-noop',
  'patch-lost-update',
  'auth-bypass-item-get',
  'expired-token-accepted',
  'list-filter-ignored',
  'amount-rounding',
];

const DRIFTS = [
  'account-balance-string',
  'client-email-renamed',
  'transaction-create-200',
  'portfolio-content-type-text',
];

function parseList(value, known, variable) {
  const names = String(value || '').split(',').map((s) => s.trim()).filter(Boolean);
  const unknown = names.filter((n) => !known.includes(n));
  if (unknown.length) {
    throw new Error(`Unknown ${variable} ${unknown.join(', ')} (known: ${known.join(', ')})`);
  }
  return new Set(names);
}

function parse(value) {
  return parseList(value, FAULTS, 'SANDBOX_FAULT');
}

function parseDrift(value) {
  return parseList(value, DRIFTS, 'CONTRACT_DRIFT');
}

// Installed BEFORE the auth middleware (faults that weaken authentication).
function installBeforeAuth(server, router, secretKey, faults) {
  if (faults.has('auth-bypass-item-get')) {
    server.get('/:resource/:id', (req, res, next) => (req.params.resource === 'auth' ? next() : router(req, res, next)));
  }
  if (faults.has('expired-token-accepted')) {
    server.use((req, res, next) => {
      const token = (req.headers.authorization || '').split(' ')[1];
      try {
        jwt.verify(token, secretKey);
        return next(); // valid token: normal path
      } catch (e) {
        try {
          jwt.verify(token, secretKey, { ignoreExpiration: true });
          return router(req, res, next); // expired but correctly signed: wrongly accepted
        } catch (ignored) {
          return next();
        }
      }
    });
  }
}

// Installed AFTER the auth middleware and BEFORE the json-server router.
function installBeforeRouter(server, router, faults) {
  if (faults.has('delete-noop')) {
    server.delete('/:resource/:id', (req, res, next) => {
      const doc = router.db.get(req.params.resource).getById(req.params.id).value();
      return doc ? res.status(200).jsonp({}) : next();
    });
  }
  if (faults.has('patch-lost-update')) {
    server.patch('/:resource/:id', (req, res, next) => {
      const doc = router.db.get(req.params.resource).getById(req.params.id).value();
      return doc ? res.status(200).jsonp({ ...doc, ...req.body, id: doc.id }) : next();
    });
  }
  if (faults.has('list-filter-ignored')) {
    server.get('/:resource', (req, res, next) => {
      for (const key of Object.keys(req.query)) {
        delete req.query[key];
      }
      next();
    });
  }
  if (faults.has('amount-rounding')) {
    server.use((req, res, next) => {
      if (['POST', 'PUT', 'PATCH'].includes(req.method) && req.body) {
        for (const field of ['balance', 'amount']) {
          if (typeof req.body[field] === 'number') {
            req.body[field] = Math.round(req.body[field]);
          }
        }
      }
      next();
    });
  }
}

// Wraps json-server's router.render (the single place every routed response is sent from). Works on a deep
// copy: res.locals.data can be the live database object, which must never be mutated.
function installDrift(router, drifts) {
  if (!drifts.size) return;
  const render = router.render;
  router.render = (req, res) => {
    const collection = new URL(req.originalUrl, 'http://sandbox').pathname.split('/')[1];
    const ok = res.statusCode < 400;
    const reshape = (fn) => {
      const data = JSON.parse(JSON.stringify(res.locals.data));
      res.locals.data = Array.isArray(data) ? data.map(fn) : fn(data);
    };
    if (ok && collection === 'accounts' && drifts.has('account-balance-string')) {
      reshape((a) => (a && typeof a.balance === 'number' ? { ...a, balance: a.balance.toFixed(2) } : a));
    }
    if (ok && collection === 'clients' && drifts.has('client-email-renamed')) {
      reshape((c) => {
        if (!c || !('email' in c)) return c;
        const { email, ...rest } = c;
        return { ...rest, emailAddress: email };
      });
    }
    if (collection === 'transactions' && req.method === 'POST' && res.statusCode === 201 && drifts.has('transaction-create-200')) {
      res.status(200);
    }
    if (ok && collection === 'portfolios' && drifts.has('portfolio-content-type-text')) {
      res.type('text/plain').send(JSON.stringify(res.locals.data));
      return;
    }
    render(req, res);
  };
}

module.exports = { FAULTS, DRIFTS, parse, parseDrift, installBeforeAuth, installBeforeRouter, installDrift };
