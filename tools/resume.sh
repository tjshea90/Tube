#!/usr/bin/env bash
# Cold-resume report. Runs automatically at session start (SessionStart hook) and by hand.
#   bash tools/resume.sh          full report
#   bash tools/resume.sh --brief  compact (used by the hook)
cd "$(git rev-parse --show-toplevel 2>/dev/null)" || exit 0
brief=0; [ "${1:-}" = "--brief" ] && brief=1
echo "=== TUBE RESUME REPORT ($(date -u +%FT%TZ)) ==="
echo "Branch: $(git branch --show-current)  HEAD: $(git log -1 --format='%h %s' 2>/dev/null)"
if git remote get-url origin >/dev/null 2>&1; then
  echo "Remote: $(git remote get-url origin | sed 's#//[^@]*@#//#')"
  git fetch -q origin 2>/dev/null
  ahead=$(git rev-list --count '@{u}..' 2>/dev/null || echo "?")
  echo "Unpushed commits: $ahead   (if >0 run: bash tools/checkpoint.sh \"sync\")"
else
  echo "!! NO GIT REMOTE: work exists only in this container. Attach tjshea90/Tube (add_repo) then:"
  echo "   git remote add origin <url> && git push -u origin main"
fi
[ -f .checkpoint/push_status ] && echo "Last push: $(cat .checkpoint/push_status)"
n=$(git status --porcelain | wc -l); echo "Uncommitted files: $n"
echo; echo "--- Recent commits ---"; git log --oneline -n $([ $brief = 1 ] && echo 6 || echo 15) 2>/dev/null
echo; echo "--- HANDOFF.md: status + exact next steps ---"
awk '/^## (Status|NEXT STEPS)/{p=1} /^## /{ if(!($0 ~ /^## (Status|NEXT STEPS)/)) p=0 } p' HANDOFF.md 2>/dev/null
[ $brief = 1 ] && { echo; echo "Read CLAUDE.md + HANDOFF.md fully before editing. Rebuild check: ./gradlew :app:assembleDebug"; exit 0; }
echo; echo "--- Full HANDOFF.md ---"; cat HANDOFF.md 2>/dev/null
