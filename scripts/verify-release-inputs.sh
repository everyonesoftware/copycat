#!/usr/bin/env bash
set -euo pipefail
root=$(git --no-replace-objects rev-parse --show-toplevel)
[[ $(cd "$root" && pwd -P) == "$(pwd -P)" ]]
[[ $(git --no-replace-objects rev-parse --is-shallow-repository) == false ]]
sha=$(git --no-replace-objects rev-parse HEAD)
[[ $sha == "${GITHUB_SHA:-$sha}" ]]
count=$(git --no-replace-objects rev-list --count "$sha")
[[ $count =~ ^[1-9][0-9]{0,4}$ ]] && (( count <= 65534 ))