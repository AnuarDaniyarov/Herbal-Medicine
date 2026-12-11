#!/bin/sh
# Encoding hygiene for tracked files (defects R4 and R18):
#   1. no file may start with a UTF-8 BOM,
#   2. no double-encoded Cyrillic (cp1251-over-UTF-8) in tracked text,
#   3. a PowerShell script with non-ASCII text must demand pwsh 7, because
#      Windows PowerShell 5.1 decodes a BOM-less script as cp1251, which is
#      how the R4 mojibake was produced in the first place.
#
# Used by both `make lint` and the CI hygiene job, so the two cannot drift.
# Runs under POSIX sh: Linux, macOS and Git Bash on Windows.
#
# This file and the CI workflow are excluded from check 2: both necessarily
# contain the byte sequences they search for.

set -u
status=0
self='scripts/check-encoding.sh'

printf 'Checking for UTF-8 BOM\n'
git ls-files | while IFS= read -r file; do
    [ -f "$file" ] || continue
    if [ "$(head -c3 "$file" | od -An -tx1 | tr -d ' \n')" = "efbbbf" ]; then
        printf 'BOM: %s\n' "$file"
    fi
done > /tmp/bom-report.$$ 2>/dev/null || true
if [ -s /tmp/bom-report.$$ ]; then
    cat /tmp/bom-report.$$
    printf 'error: the files above start with a UTF-8 BOM\n'
    status=1
fi
rm -f /tmp/bom-report.$$

printf 'Checking for double-encoded Cyrillic\n'
if git grep -nI -e 'Р¤' -e 'Р“' -e 'РњР' \
        -- . ":!.github/workflows/ci.yml" ":!$self"; then
    printf 'error: found double-encoded Cyrillic; regenerate the seed with pwsh 7+\n'
    status=1
fi

printf 'Checking that non-ASCII PowerShell scripts require pwsh 7\n'
for file in scripts/*.ps1; do
    [ -f "$file" ] || continue
    if LC_ALL=C grep -q '[^ -~	]' "$file" && ! grep -qi '^#Requires -Version 7' "$file"; then
        printf 'error: %s has non-ASCII text without "#Requires -Version 7.0"\n' "$file"
        status=1
    fi
done

if [ "$status" -eq 0 ]; then
    printf 'Encoding hygiene passed\n'
fi
exit "$status"
