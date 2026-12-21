"""Derive operation coverage of the BASELINE run (79ef951) from its console log.

The baseline had no request instrumentation, so this script reconstructs which spec operations were
called and which statuses came back from RestAssured's log().all()/prettyPeek() output
("Request method:", "Request URI:", "HTTP/1.1 <status>"). Requests and responses are paired in log order;
in the baseline only the four parallel logins interleave and all four answered 200, so the pairing is exact.

usage: python derive_operation_coverage.py <baseline-console.log> <contract/openapi.yaml> <out.json>
"""
import json
import re
import sys

import yaml


def main(log_path, spec_path, out_path):
    lines = open(log_path, encoding="utf-8", errors="replace").read().splitlines()
    methods = [l.split("\t", 1)[1].strip() for l in lines if l.startswith("Request method:")]
    uris = [l.split("\t", 1)[1].strip() for l in lines if l.startswith("Request URI:")]
    statuses = [l.split()[1] for l in lines if re.match(r"^HTTP/1\.1 \d{3}", l)]
    spec = yaml.safe_load(open(spec_path, encoding="utf-8"))
    ops = []
    for path, item in spec["paths"].items():
        for m, op in item.items():
            if m in ("get", "post", "put", "patch", "delete"):
                rx = "^" + re.sub(r"\{[^}]+\}", "[^/]+", path) + "$"
                ops.append({"operationId": op["operationId"], "method": m.upper(), "path": path, "rx": rx,
                            "documentedStatuses": sorted(op["responses"]), "observedStatuses": {}})
    outside = []
    for method, uri, status in zip(methods, uris, statuses):
        p = re.sub(r"^https?://[^/]+", "", uri).split("?")[0]
        hit = next((o for o in ops if o["method"] == method and re.match(o["rx"], p)), None)
        if hit is None:
            outside.append(f"{method} {p}")
            continue
        hit["observedStatuses"][status] = hit["observedStatuses"].get(status, 0) + 1
    documented = sum(len(o["documentedStatuses"]) for o in ops)
    exercised_pairs = sum(1 for o in ops for s in o["observedStatuses"] if s in o["documentedStatuses"])
    for o in ops:
        o["missingStatuses"] = [s for s in o["documentedStatuses"] if s not in o["observedStatuses"]]
        del o["rx"]
    report = {
        "generatedBy": "docs/quality/artifacts/baseline/derive_operation_coverage.py (log-derived; baseline had no instrumentation)",
        "run": "baseline 79ef951, local, ./mvnw clean test against the unmodified server on port 3200",
        "spec": {"path": "contract/openapi.yaml", "version": spec["info"]["version"]},
        "summary": {
            "operations": len(ops),
            "operationsExercised": sum(1 for o in ops if o["observedStatuses"]),
            "documentedResponses": documented,
            "documentedResponsesExercised": exercised_pairs,
            "requests": len(statuses),
            "requestsOutsideSpec": len(outside),
        },
        "operations": ops,
        "requestsOutsideSpec": outside,
    }
    json.dump(report, open(out_path, "w", encoding="utf-8"), indent=2)
    print(json.dumps(report["summary"]))


if __name__ == "__main__":
    main(*sys.argv[1:4])
