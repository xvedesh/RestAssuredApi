// CommonJS syntax for importing modules
const fs = require('fs');
const path = require('path');
const express = require('express');
const jsonServer = require('json-server');
const jwt = require('jsonwebtoken');

// ---------------------------------------------------------------------------
// Runtime configuration (all optional; defaults preserve the original behavior)
//   PORT        listen port                                   (default 3000)
//   DB_MODE     "file"   -> read/write ./clients.json in place (default, legacy)
//               "memory" -> load clients.json once, keep all writes in memory,
//                           so test runs never mutate the checked-in seed file
//   JWT_SECRET  HMAC key used to sign/verify mock tokens      (default: the original demo key)
//
// Test-only switches (never set by the normal suite), see test-faults.js:
//   SANDBOX_FAULT=<fault>[,...]   injects a server defect (regression proofs for the functional suite)
//   CONTRACT_DRIFT=<drift>[,...]  changes the response shape (regression proofs for the OpenAPI contract)
// ---------------------------------------------------------------------------
const PORT = Number(process.env.PORT || 3000);
const DB_MODE = (process.env.DB_MODE || 'file').toLowerCase();
const SEED_FILE = path.join(__dirname, 'clients.json');

if (!['file', 'memory'].includes(DB_MODE)) {
  console.error(`Unsupported DB_MODE "${DB_MODE}" (expected "file" or "memory")`);
  process.exit(2);
}

const server = jsonServer.create();
const router = DB_MODE === 'memory'
  ? jsonServer.router(JSON.parse(fs.readFileSync(SEED_FILE, 'utf8')))
  : jsonServer.router('clients.json'); // legacy: file next to the working directory, written in place
const middlewares = jsonServer.defaults();
const testFaults = process.env.SANDBOX_FAULT || process.env.CONTRACT_DRIFT ? require('./test-faults') : null;
const activeFaults = testFaults ? testFaults.parse(process.env.SANDBOX_FAULT) : new Set();
const activeDrift = testFaults ? testFaults.parseDrift(process.env.CONTRACT_DRIFT) : new Set();
if (testFaults) {
  testFaults.installDrift(router, activeDrift);
}

// Secret key for JWT signing and encryption (sandbox-only demo key; override with JWT_SECRET)
const SECRET_KEY = process.env.JWT_SECRET || '36bc4058ddcb5b7d71a2c9a1700bc1f467910e032c3891143eb0ae489f3c0289';

// Create a token from a payload
function createToken(payload) {
  return jwt.sign(payload, SECRET_KEY, { expiresIn: '1h' });
}

// Verify the token
function verifyToken(token) {
  return jwt.verify(token, SECRET_KEY);
}

// Middleware for checking if the user is authenticated
function isAuthenticated(req) {
  if (req.headers.authorization) {
    const token = req.headers.authorization.split(' ')[1];
    try {
      return verifyToken(token);
    } catch (e) {
      return false;
    }
  }
  return false;
}

server.use(middlewares);
server.use(express.json());

// Mock users database
const users = [
  { id: 1, username: 'user1', password: 'password1' },
  { id: 2, username: 'user2', password: 'password2' },
  // Add more mock users as needed
];

// Helper function to simulate user validation
function validateCredentials(username, password) {
  // In a real application, you'd hash the password and check against the database.
  // Here we're just doing a simple lookup for demonstration purposes.
  const user = users.find(u => u.username === username && u.password === password);
  return user;
}

// Login route
server.post('/auth/login', (req, res) => {
  const { username, password } = req.body;
  const user = validateCredentials(username, password);
  if (user) {
    // User is valid, create a token with the username as the subject or payload.
    const accessToken = createToken({ sub: user.username });
    res.status(200).jsonp({ accessToken });
  } else {
    // If credentials are not valid, return an error.
    res.status(401).jsonp({ message: 'Authentication failed' });
  }
});

if (testFaults) {
  testFaults.installBeforeAuth(server, router, SECRET_KEY, activeFaults);
}

// Protect routes
server.use((req, res, next) => {
  if (req.path !== '/auth/login' && !isAuthenticated(req)) {
    res.status(403).jsonp({ message: 'Not authorized' });
  } else {
    next();
  }
});

if (testFaults) {
  testFaults.installBeforeRouter(server, router, activeFaults);
}

// Duplicate ids: json-server throws "Insert failed, duplicate id" inside its router and its own error
// handler answers HTTP 500 with the raw stack trace (leaking local file paths). Reject the documented
// conflict before the router instead: 409 {"message":"Duplicate id"}. Uses the same id comparison as
// json-server (lodash-id getById compares ids as strings).
server.post('/:resource', (req, res, next) => {
  const collection = router.db.get(req.params.resource);
  const id = req.body ? req.body.id : undefined;
  if (id !== undefined && id !== null && Array.isArray(collection.value()) && collection.getById(id).value()) {
    res.status(409).jsonp({ message: 'Duplicate id' });
    return;
  }
  next();
});

server.use(router);

const httpServer = server.listen(PORT, () => {
  console.log(`JSON Server is running with mock authentication on port ${PORT} (DB_MODE=${DB_MODE})`);
  if (activeFaults.size) {
    console.log(`TEST-ONLY SANDBOX_FAULT active: ${[...activeFaults].join(', ')}`);
  }
  if (activeDrift.size) {
    console.log(`TEST-ONLY CONTRACT_DRIFT active: ${[...activeDrift].join(', ')}`);
  }
});

process.on('SIGTERM', () => {
  console.log('SIGTERM received. Shutting down gracefully...');
  httpServer.close(() => {
    process.exit(0);
  });
});
