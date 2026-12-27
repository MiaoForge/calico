"""Translate the Codex bot's current review summary into a required commit status."""

import json
import os
import subprocess
import sys

BOT_ID = 199175422
HEADER = "<!-- codex-pull-request-review-summary -->"
PREFIX = "<!-- codex-review-state:v1 "
QUERY = """
query($owner: String!, $repo: String!, $number: Int!, $endCursor: String) {
  repository(owner: $owner, name: $repo) {
    pullRequest(number: $number) {
      comments(first: 100, after: $endCursor) {
        nodes {
          author { ... on Bot { databaseId } }
          editor { ... on Bot { databaseId } }
          lastEditedAt
          body
        }
        pageInfo { hasNextPage endCursor }
      }
    }
  }
}
"""


def clean(review, sha):
    return (
        isinstance(review, dict)
        and review.get("commit_sha") == sha
        and review.get("status") == "completed"
        and review.get("has_any_findings") is False
        and review.get("has_unresolved_findings") is False
    )


def evaluate(comments, sha):
    summaries = [c for c in comments if (c["author"] or {}).get("databaseId") == BOT_ID
                 and c["body"].startswith(HEADER)]
    if len(summaries) != 1:
        return "pending", "Waiting for a unique Codex review summary"
    summary = summaries[0]
    if summary["lastEditedAt"] and (summary["editor"] or {}).get("databaseId") != BOT_ID:
        return "failure", "Codex summary edited by another account"

    # The summary is an undocumented format. Unknown versions must never pass.
    try:
        line = summary["body"].splitlines()[1]
        if not line.startswith(PREFIX) or not line.endswith(" -->"):
            raise ValueError
        state = json.loads(line[len(PREFIX):-4])
        review = state["code_review"]
        security = state["security_review"]
    except (ValueError, KeyError, TypeError, IndexError):
        return "failure", "Unrecognized Codex review summary"

    if isinstance(review, dict) and review.get("commit_sha") != sha:
        return "pending", "Waiting for Codex to review this commit"
    if not clean(review, sha):
        return "failure", "Code review incomplete or findings reported"
    inactive = dict(commit_sha=None, status=None, has_any_findings=None, has_unresolved_findings=None)
    if security != inactive and not clean(security, sha):
        return "failure", "Security review incomplete or findings reported"
    return "success", "Codex completed review without findings"


def api(*args):
    return json.loads(subprocess.check_output(["gh", "api", *args]))


def main(number):
    repo = os.environ["GITHUB_REPOSITORY"]
    pr = api(f"repos/{repo}/pulls/{number}")
    if pr["state"] != "open" or pr["base"]["ref"] != "main":
        return
    sha = pr["head"]["sha"]

    def publish(status, description):
        print(sha, status, description)
        api(f"repos/{repo}/statuses/{sha}", "-f", "context=Codex Review Gate",
            "-f", f"state={status}", "-f", f"description={description}")

    publish("pending", "Checking Codex review summary")
    owner, name = repo.split("/")
    pages = api("graphql", "--paginate", "--slurp", "-f", f"query={QUERY}",
                "-f", f"owner={owner}", "-f", f"repo={name}", "-F", f"number={number}")
    comments = [c for page in pages for c in
                page["data"]["repository"]["pullRequest"]["comments"]["nodes"]]
    publish(*evaluate(comments, sha))


if __name__ == "__main__":
    main(int(sys.argv[1]))
