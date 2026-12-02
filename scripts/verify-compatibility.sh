#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

# Leave the repository's Gradle properties in control unless explicitly overridden.
gradle_args=(--no-daemon)
if [[ -n "${AGP_VERSION:-}" ]]; then
    gradle_args+=("-PTRACEFIX_AGP_VERSION=${AGP_VERSION}")
fi
if [[ -n "${COMPILE_SDK:-}" ]]; then
    gradle_args+=("-PTRACEFIX_COMPILE_SDK=${COMPILE_SDK}")
fi
if [[ -n "${REMOTE_PLUGIN_VERSION:-}" ]]; then
    gradle_args+=("-PTRACEFIX_VERSION_REMOTE=${REMOTE_PLUGIN_VERSION}")
fi
run_gradle() {
    "${GRADLE_BIN:-./gradlew}" "${gradle_args[@]}" "$@"
}

method_block() {
    local class_ref="$1"
    local method_marker="$2"
    javap -classpath "${class_ref%:*}" -c -p "${class_ref##*:}" | awk -v marker="${method_marker}" '
        /^  [^ ]/ {
            in_method = index($0, marker) > 0 && index($0, "(") > 0
            if (in_method) found++
        }
        in_method { print }
        END {
            if (found != 1) {
                print "Expected exactly one method matching " marker ", found " found+0 > "/dev/stderr"
                exit 1
            }
        }
    '
}

assert_contains() {
    local text="$1"
    local expected="$2"
    local message="$3"
    if ! grep -Fq "${expected}" <<< "${text}"; then
        echo "ERROR: ${message}"
        echo "${text}"
        exit 1
    fi
}

assert_not_contains() {
    local text="$1"
    local unexpected="$2"
    local message="$3"
    if grep -Fq "${unexpected}" <<< "${text}"; then
        echo "ERROR: ${message}"
        echo "${text}"
        exit 1
    fi
}

assert_method_traced() {
    local class_file="$1"
    local method_marker="$2"
    local block
    block="$(method_block "${class_file}" "${method_marker}")"
    assert_contains "${block}" "android/os/Trace.beginSection" "${method_marker} missing Trace.beginSection in ${class_file}"
    assert_contains "${block}" "android/os/Trace.endSection" "${method_marker} missing Trace.endSection in ${class_file}"
}

assert_method_not_traced() {
    local class_file="$1"
    local method_marker="$2"
    local block
    block="$(method_block "${class_file}" "${method_marker}")"
    assert_not_contains "${block}" "android/os/Trace.beginSection" "${method_marker} should not be traced in ${class_file}"
    assert_not_contains "${block}" "android/os/Trace.endSection" "${method_marker} should not be traced in ${class_file}"
}

verify_java_fixture() {
    local module="$1"
    local variant="$2"
    local jar="${module}/build/tracefix-fixtures/${variant}.jar"
    local main_class="${jar}:com.androidperformance.test.MainActivity"
    local abstract_class="${main_class}\$AbstractFixture"
    local interface_class="${jar}:com.androidperformance.test.DefaultTraceInterface"

    assert_method_traced "${main_class}" "traceExceptionDemo(boolean)"
    assert_contains "$(method_block "${main_class}" "traceExceptionDemo(boolean)")" "athrow" "traceExceptionDemo missing exceptional path in ${main_class}"
    assert_method_traced "${main_class}" "overloadedDemo(int)"
    assert_method_traced "${main_class}" "overloadedDemo(java.lang.String)"
    assert_method_traced "${main_class}" "synchronizedDemo(int)"
    assert_method_traced "${main_class}" "testLongMethodName"
    assert_method_not_traced "${main_class}" "nativeMethod()"
    assert_method_traced "${abstract_class}" "concreteBaseMethod()"
    assert_method_not_traced "${abstract_class}" "abstractMethod()"
    assert_method_traced "${interface_class}" "defaultInterfaceMethod()"
}

verify_kotlin_fixture() {
    local module="$1"
    local variant="$2"
    local class_file="${module}/build/tracefix-fixtures/${variant}.jar:com.androidperformance.samplekt.ScrollingActivity"

    assert_method_traced "${class_file}" "traceExceptionDemo(boolean)"
    assert_contains "$(method_block "${class_file}" "traceExceptionDemo(boolean)")" "athrow" "traceExceptionDemo missing exceptional path in ${class_file}"
    assert_method_traced "${class_file}" "overloadedDemo(int)"
    assert_method_traced "${class_file}" "overloadedDemo(java.lang.String)"
    assert_method_traced "${class_file}" "synchronizedDemo(int)"
    assert_method_traced "${class_file}" "defaultArgDemo(int)"
    assert_method_not_traced "${class_file}" 'defaultArgDemo$default'
}

run_check() {
    local label="$1"
    local module="$2"
    local plugin_source="$3"
    local verifier="$4"

    echo "=== ${label}: AGP ${AGP_VERSION:-project default} / ${plugin_source} plugin / module ${module} ==="
    if [[ "${plugin_source}" == "local" ]]; then
        ./gradlew --no-daemon \
            :android-systrace-plugin:publishTraceFixLocalPublicationToMavenLocal

        run_gradle \
            -PTRACEFIX_ENABLE_DEMOS=true -PTRACEFIX_VERIFY_MODULES=true \
            :fixture-library:exportDebugFixtureClasses :fixture-library:exportReleaseFixtureClasses \
            :fixtureFeature:exportDebugFixtureClasses :fixtureFeature:exportReleaseFixtureClasses \
            :"${module}":assembleDebug \
            :"${module}":assembleRelease \
            :"${module}":exportDebugFixtureClasses \
            :"${module}":exportReleaseFixtureClasses \
            :"${module}":verifyReleasePackagedTrace
        local library="scripts/fixtures/library/build/tracefix-fixtures"
        local feature="scripts/fixtures/feature/build/tracefix-fixtures"
        assert_method_traced "${library}/debug.jar:tracefix.fixture.LibraryProbe" "value()"
        assert_contains "$(method_block "${library}/debug.jar:tracefix.fixture.LibraryProbe" "value()")" \
            'android/os/Build$VERSION.SDK_INT' "library minSdk requires a Trace API guard"
        assert_method_not_traced "${library}/release.jar:tracefix.fixture.LibraryProbe" "value()"
        assert_method_traced "${feature}/debug.jar:tracefix.fixture.FeatureProbe" "value()"
        assert_method_traced "${feature}/release.jar:tracefix.fixture.FeatureProbe" "value()"
    elif [[ "${plugin_source}" == "remote" ]]; then
        ./gradlew --no-daemon \
            :android-systrace-plugin:publishTraceFixReleasePublicationToTracefixRemoteRepository

        run_gradle \
            -PTRACEFIX_ENABLE_REMOTE_DEMOS=true \
            -PTRACEFIX_REMOTE_REPO_URL="${REMOTE_REPO_URL:-file://${ROOT_DIR}/build/tracefix-remote-repo}" \
            :"${module}":assembleDebug \
            :"${module}":assembleRelease \
            :"${module}":exportDebugFixtureClasses \
            :"${module}":exportReleaseFixtureClasses \
            :"${module}":verifyReleasePackagedTrace
    else
        echo "ERROR: unknown plugin source '${plugin_source}'"
        exit 1
    fi

    "${verifier}" "${module}" "debug"
    "${verifier}" "${module}" "release"
    echo "PASS: ${label}"
}

run_check "Android 17 local Java fixture" "android-systrace-sample-high-local-debug" "local" "verify_java_fixture"
run_check "Android 17 remote Kotlin fixture" "android-systrace-sample-remote-debug" "remote" "verify_kotlin_fixture"

echo "All Android 17 compatibility demos passed."
