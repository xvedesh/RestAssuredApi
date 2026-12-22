"""Characterization probes of the sandbox behavior (synthetic data; tokens are never printed).

usage: python probe_sandbox.py http://localhost:3200
Creates only records with ids prefixed "probe-" and deletes them again.
"""
import json
import sys
import urllib.error
import urllib.request

BASE = sys.argv[1].rstrip("/")


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


def show(label, status, text):
    text = " ".join(text.split())
    print(f"{label:<62} HTTP {status}  {text[:150]}")


status, text = call("POST", "/auth/login", {"username": "user1", "password": "password1"})
tok = json.loads(text)["accessToken"]
show("POST /auth/login user1/password1 (token not printed)", status, '{"accessToken": "<jwt>"}')
show("POST /auth/login wrong password", *call("POST", "/auth/login", {"username": "user1", "password": "x"}))
show("GET /clients/1 without token", *call("GET", "/clients/1"))
show("GET /clients/1 with garbage token", *call("GET", "/clients/1", token="garbage"))
show("GET /clients/does-not-exist", *call("GET", "/clients/does-not-exist", token=tok))
show("PUT /clients/does-not-exist", *call("PUT", "/clients/does-not-exist", {"firstName": "x"}, tok))
show("POST /clients with existing id 1 (duplicate)", *call("POST", "/clients", {"id": 1, "firstName": "dup"}, tok))
show("POST /accounts {} (no field validation?)", *call("POST", "/accounts", {"id": "probe-empty"}, tok))
call("DELETE", "/accounts/probe-empty", token=tok)
show("POST /clients probe-c1", *call("POST", "/clients", {"id": "probe-c1", "firstName": "A", "lastName": "B", "address": {"city": "X", "zipCode": "1"}}, tok))
show("PUT /clients/probe-c1 body id=hijack, no lastName/address", *call("PUT", "/clients/probe-c1", {"id": "hijack", "firstName": "B"}, tok))
show("GET /clients/hijack", *call("GET", "/clients/hijack", token=tok))
show("PATCH /clients/probe-c1 {address:{city}} (partial nested)", *call("PATCH", "/clients/probe-c1", {"address": {"city": "Y"}}, tok))
show("POST /accounts probe-a1 clientId=probe-c1", *call("POST", "/accounts", {"id": "probe-a1", "clientId": "probe-c1", "balance": 5}, tok))
show("POST /transactions probe-t1 clientId+accountId", *call("POST", "/transactions", {"id": "probe-t1", "clientId": "probe-c1", "accountId": "probe-a1"}, tok))
show("POST /transactions probe-t2 accountId only", *call("POST", "/transactions", {"id": "probe-t2", "accountId": "probe-a1"}, tok))
show("DELETE /clients/probe-c1", *call("DELETE", "/clients/probe-c1", token=tok))
show("  GET /accounts/probe-a1 after client delete", *call("GET", "/accounts/probe-a1", token=tok))
show("  GET /transactions/probe-t1 after client delete", *call("GET", "/transactions/probe-t1", token=tok))
show("  GET /transactions/probe-t2 (orphan, accountId only)", *call("GET", "/transactions/probe-t2", token=tok))
call("POST", "/clients", {"id": "probe-x"}, tok)
show("DELETE /clients/probe-x (unrelated)", *call("DELETE", "/clients/probe-x", token=tok))
show("  GET /transactions/probe-t2 after an unrelated DELETE", *call("GET", "/transactions/probe-t2", token=tok))
show("POST /accounts balance 9007199254740993 (2^53+1)", *call("POST", "/accounts", {"id": "probe-n", "clientId": 1, "balance": 9007199254740993}, tok))
call("DELETE", "/accounts/probe-n", token=tok)
show("POST /clients/1/accounts (nested route, unadvertised)", *call("POST", "/clients/1/accounts", {"id": "probe-a9", "balance": 1}, tok))
call("DELETE", "/accounts/probe-a9", token=tok)
