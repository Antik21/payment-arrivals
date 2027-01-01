# Shared by the release scripts: Gradle also exits with 0 when a task was skipped or had nothing to do.
fail() {
    echo "release check: $1" >&2
    exit 1
}

# The task executed now. For tasks whose point is the running: tests, checks, programs.
ran() {
    grep -qx "> Task $2" "$1" || fail "$2 did not execute"
}

# The task has its result, now or from an earlier run with the same inputs.
built() {
    grep -qxE "> Task $2( UP-TO-DATE| FROM-CACHE)?" "$1" || fail "$2 produced nothing"
}
