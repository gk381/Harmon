#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v gh >/dev/null || { echo 'Install GitHub CLI (gh) first.'; exit 1; }
gh auth status >/dev/null
if [ -d .git ]; then echo 'This folder is already a Git repository. Refusing to overwrite its remote.'; exit 1; fi
name="${1:-Harmon}"
owner="$(gh api user --jq .login)"
[[ "$name" =~ ^[A-Za-z0-9_.-]+$ ]] && [[ "$name" != '.' && "$name" != '..' ]] || exit 1
# Abort if the name is already in use; never overwrite an existing repository.
if gh repo view "$owner/$name" >/dev/null 2>&1; then echo 'Repository already exists; choose another name.'; exit 1; fi
git init -b main
git add .
git commit -m 'Initial independent Harmon source'
gh repo create "$owner/$name" --public --source=. --remote=origin --push
printf '\nRepository: https://github.com/%s/%s\n' "$owner" "$name"
echo 'Configure the four release signing secrets before running the release workflow.'
