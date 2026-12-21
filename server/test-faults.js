// Test-only fault injection for regression proofs. Loaded by index.js ONLY when SANDBOX_FAULT is set;
// the normal suite, README commands, Docker and CI's normal lane never set it.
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
const jwt = require('jsonwebtoken');

const FAULTS = [
  'delete-noop',
  'patch-lost-update',
  'auth-bypass-item-get',
  'expired-token-accepted',
  'list-filter-ignored',
  'amount-rounding',
];

function parse(value) {
  const names = String(value || '').split(',').map((s) => s.trim()).filter(Boolean);
  const unknown = names.filter((n) => !FAULTS.includes(n));
  if (unknown.length) {
    throw new Error(`Unknown SANDBOX_FAULT ${unknown.join(', ')} (known: ${FAULTS.join(', ')})`);
  }
  return new Set(names);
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

module.exports = { FAULTS, parse, installBeforeAuth, installBeforeRouter };
