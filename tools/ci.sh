#!/usr/bin/env bash
# usage: ci.sh "message"  -> commit all, push, wait for this commit's runs, print failures
cd "/c/Users/mab dental/Documents/transy" || exit 1
git add -A && git -c user.name=Lester0961 -c user.email=196765233+Lester0961@users.noreply.github.com commit -q -m "$1" -m "Generated with [Devin](https://devin.ai)" -m "Co-Authored-By: Devin <158243242+devin-ai-integration[bot]@users.noreply.github.com>"
git push -q || exit 1
sleep 15
for id in $(gh run list --commit "$(git rev-parse HEAD)" --json databaseId -q '.[].databaseId'); do
  gh run watch "$id" --interval 20 >/dev/null 2>&1
  gh run view "$id" --json workflowName,conclusion,databaseId -q '"\(.workflowName) \(.databaseId) \(.conclusion)"'
  gh run view "$id" --json conclusion -q .conclusion | grep -q success || gh run view "$id" --log-failed | cut -d' ' -f2- | grep -E -A10 "What went wrong|^e: |error:|Error:|FAILED|Lint found" | cut -c1-240 | head -40
done
