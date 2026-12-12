#!/usr/bin/env python3
"""
Agentic AI Code Reviewer Gate for GitHub Actions.
Analyzes changed Java, HTML, Dockerfile, and CI/CD files for security,
Java 21 best practices, and code quality before permitting S3/ECR deployment.
"""
import json
import os
import subprocess
import sys
import urllib.request
from pathlib import Path

TARGET_EXTS = {".java", ".html", ".xml", ".yml", ".yaml", ".py"}
TARGET_NAMES = {"Dockerfile", "Jenkinsfile"}


def get_changed_files() -> list[str]:
    try:
        out = subprocess.check_output(
            ["git", "diff", "--name-only", "HEAD~1", "HEAD"],
            text=True,
            stderr=subprocess.DEVNULL,
        )
        files = [f.strip() for f in out.splitlines() if f.strip()]
        if files:
            return files
    except subprocess.CalledProcessError:
        pass
    return [
        "pom.xml",
        "Dockerfile",
        "Jenkinsfile",
        "src/main/java/com/lacharreada/LaCharreadaApplication.java",
    ]


def collect_code_context(files: list[str]) -> str:
    chunks = []
    for f in files:
        p = Path(f)
        if not p.is_file():
            continue
        if p.suffix not in TARGET_EXTS and p.name not in TARGET_NAMES:
            continue
        content = p.read_text(encoding="utf-8", errors="replace")[:6000]
        chunks.append(f"=== FILE: {f} ===\n{content}\n")
    return "\n".join(chunks)[:24000]


def call_llm_review(code_bundle: str, api_key: str, model: str) -> dict:
    system_prompt = (
        "You are a Principal Software Engineer & AppSec Reviewer. "
        "Review the supplied Java 21 / Spring Boot / DevOps code for: "
        "(1) OWASP security vulnerabilities or hardcoded secrets, "
        "(2) Java 21 & Spring Boot reliability, "
        "(3) Dockerfile & CI/CD best practices. "
        "Return ONLY valid JSON with keys: "
        "score (0-100 integer), verdict ('APPROVED' or 'CHANGES_REQUESTED'), "
        "summary (string), findings (array of {severity, file, issue, recommendation})."
    )
    payload = json.dumps({
        "model": model,
        "temperature": 0.1,
        "response_format": {"type": "json_object"},
        "messages": [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": code_bundle},
        ],
    }).encode("utf-8")

    req = urllib.request.Request(
        "https://api.openai.com/v1/chat/completions",
        data=payload,
        headers={
            "Authorization": f"Bearer {api_key}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        data = json.loads(resp.read().decode("utf-8"))
        return json.loads(data["choices"][0]["message"]["content"])


def set_github_output(name: str, value: str) -> None:
    out_file = os.getenv("GITHUB_OUTPUT")
    if out_file:
        with open(out_file, "a", encoding="utf-8") as fh:
            fh.write(f"{name}={value}\n")


def main() -> int:
    api_key = os.getenv("OPENAI_API_KEY", "").strip()
    model = os.getenv("AI_MODEL", "gpt-4o-mini")
    min_score = int(os.getenv("MIN_QUALITY_SCORE", "75"))

    files = get_changed_files()
    bundle = collect_code_context(files)

    if not api_key:
        report = (
            "## Agentic AI Code Review Gate\n\n"
            "**Status:** `CHANGES_REQUESTED` (Missing `OPENAI_API_KEY` secret)\n\n"
            "Configure `OPENAI_API_KEY` in GitHub Repository Secrets to enable automated AI review before deployment."
        )
        Path("ai-review-report.md").write_text(report, encoding="utf-8")
        set_github_output("verdict", "CHANGES_REQUESTED")
        set_github_output("score", "0")
        print(report)
        return 1

    result = call_llm_review(bundle, api_key, model)
    score = int(result.get("score", 0))
    verdict = result.get("verdict", "CHANGES_REQUESTED")
    if score < min_score:
        verdict = "CHANGES_REQUESTED"

    lines = [
        "## Agentic AI Code Review Gate",
        f"- **Verdict:** `{verdict}`",
        f"- **Quality & Security Score:** `{score}/100` (minimum `{min_score}`)",
        f"- **Summary:** {result.get('summary', 'No summary returned.')}",
        "",
        "### Findings",
    ]
    findings = result.get("findings", [])
    if not findings:
        lines.append("- No critical or major issues detected.")
    else:
        for item in findings:
            lines.append(
                f"- **[{item.get('severity', 'INFO')}]** `{item.get('file', 'repo')}`: "
                f"{item.get('issue', '')} — *Fix:* {item.get('recommendation', '')}"
            )

    Path("ai-review-report.md").write_text("\n".join(lines), encoding="utf-8")
    set_github_output("verdict", verdict)
    set_github_output("score", str(score))
    print("\n".join(lines))

    return 0 if verdict == "APPROVED" else 1


if __name__ == "__main__":
    sys.exit(main())
