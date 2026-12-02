package com.buas.vars

import org.junit.Test

/**
 * Runs whole pipelines (with bat mocked) to pin down orchestration:
 * stage order, matrix/only expansion, alerts and cleanup in `finally`.
 */
class StagesRunTest extends LibraryPipelineTest {

    static final Map CMAKE_PARAMS = [
        REFRESH_PARAMETERS: false,
        CLEAN_WORKSPACE:    true,
        GIT_REPO_URL:       'https://example.com/game.git',
        GIT_BRANCH:         'main',
        CMAKE_SOURCE_DIR:   '.',
        CMAKE_BUILD_DIR:    'build',
        CMAKE_GENERATOR:    'Ninja',
        CMAKE_CONFIG:       'Debug',
        CMAKE_PLATFORM:     'x64',
        ZIP_SOURCE_DIR:     'build/bin',
        DISCORD_WEBHOOK:    'https://discord.example/webhook',
    ]

    @Override
    void setUp() {
        super.setUp()
        batHandler = { Map args ->
            if (args.returnStdout) {
                return args.script.contains('rev-parse') ? 'C:\\ws>git rev-parse HEAD\nabc123\n' : ''
            }
            return 0
        }
    }

    @Test
    void runsModulesInCategoryOrderThenAlertsAndCleansUp() {
        runJenkinsfile('git-cmake-run.Jenkinsfile', CMAKE_PARAMS)

        // Registration order in the Jenkinsfile is discord, zip, cmake, git;
        // execution follows category order with alerts last.
        assert stageNames() == ['Git Sync', 'CMake Build', 'Zip Package', 'Discord Alert']

        def scripts = batScripts()
        def configure = scripts.findIndexOf { it.contains('cmake -S "." -B "build" -G "Ninja"') }
        def build = scripts.findIndexOf { it.contains('cmake --build "build" --config Debug') }
        def curl = scripts.findIndexOf { it.startsWith('curl -X POST') }
        assert 0 <= configure && configure < build && build < curl

        assert helper.callStack.any { it.methodName == 'cleanWs' }
        assert binding.getVariable('currentBuild').result == 'SUCCESS'
    }

    @Test
    void discordMessageIncludesBuildInfo() {
        runJenkinsfile('git-cmake-run.Jenkinsfile', CMAKE_PARAMS)

        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl.contains('Revision: abc123')
        assert curl.contains('Debug (x64) Game has succeeded')
        assert curl.endsWith('https://discord.example/webhook')
    }

    @Test
    void matrixRunsInnerModulesPerCombinationAndOnlyFilters() {
        runJenkinsfile('cmake-matrix-run.Jenkinsfile', CMAKE_PARAMS)

        def builds = batScripts().findAll { it.contains('cmake --build') }
        assert builds.size() == 2
        assert builds[0].contains('--config Debug')
        assert builds[1].contains('--config Release')

        // only(CMAKE_CONFIG: 'Release') { zip.pack() } runs once
        def zips = helper.callStack.findAll { it.methodName == 'powershell' }
        assert zips.size() == 1

        assert stageNames().containsAll(['Matrix', 'Debug', 'Release'])
    }

    @Test
    void alertAfterMatrixKnowsTheBuildConfig() {
        runJenkinsfile('cmake-matrix-run.Jenkinsfile', CMAKE_PARAMS)

        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl.contains('Debug, Release (x64) Game has succeeded')
        assert curl.contains('Revision: abc123')
    }

    @Test
    void abortedBuildIsReportedAsAborted() {
        batHandler = { Map args ->
            if (args.script.contains('cmake --build')) throw new org.jenkinsci.plugins.workflow.steps.FlowInterruptedException()
            args.returnStdout ? '' : 0
        }
        binding.setVariable('params', CMAKE_PARAMS)

        try {
            runScript('test/resources/jenkinsfiles/git-cmake-run.Jenkinsfile')
            assert false, 'expected the build to stop'
        } catch (InterruptedException e) {
            // expected
        }

        assert binding.getVariable('currentBuild').result == 'ABORTED'
        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl?.contains('ABORTED')
    }

    @Test
    void failedMatrixCombinationStillReachesTheAlert() {
        batHandler = { Map args ->
            if (args.script.contains('--config Release')) throw new Exception('compile error')
            args.returnStdout ? '' : 0
        }
        binding.setVariable('params', CMAKE_PARAMS)

        try {
            runScript('test/resources/jenkinsfiles/cmake-matrix-run.Jenkinsfile')
            assert false, 'expected the build to fail'
        } catch (Exception e) {
            assert e.message == 'compile error'
        }

        // Debug finished and is reported; Release failed before setting its config
        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl.contains('Debug (x64) Game has failed')
    }

    // ── settings ──

    private List<String> nodeLabels() {
        helper.callStack.findAll { it.methodName == 'node' }.collect { it.args[0].toString() }
    }

    private List<String> workspaces() {
        helper.callStack.findAll { it.methodName == 'ws' }.collect { it.args[0].toString() }
    }

    @Test
    void defaultSettingsUseWindowsAgentAndJenkinsFolder() {
        runJenkinsfile('git-cmake-run.Jenkinsfile', CMAKE_PARAMS)

        assert nodeLabels() && nodeLabels().every { it == 'Windows' }
        assert workspaces() && workspaces().every { it == 'C:\\Jenkins\\Team/Game' }
    }

    @Test
    void settingsChooseAgentAndWorkspaceRoot() {
        // Includes the nodes used while declaring parameters (git ls-remote,
        // CMakePresets.json lookup), not only the build itself.
        runJenkinsfile('settings.Jenkinsfile', CMAKE_PARAMS)

        assert nodeLabels().size() >= 3
        assert nodeLabels().every { it == 'Win-GPU' }
        assert workspaces() && workspaces().every { it == 'D:\\Builds\\Team/Game' }
    }

    @Test
    void settingsResetForTheNextPipeline() {
        runJenkinsfile('settings.Jenkinsfile', CMAKE_PARAMS)
        helper.callStack.clear()

        runJenkinsfile('git-cmake-run.Jenkinsfile', CMAKE_PARAMS)
        assert nodeLabels().every { it == 'Windows' }
    }

    @Test
    void unknownSettingFailsTheBuild() {
        try {
            runJenkinsfile('unknown-setting.Jenkinsfile', CMAKE_PARAMS)
            assert false, 'expected the build to fail'
        } catch (Exception e) {
            assert e.message.contains('Unknown stages() setting(s): agnet')
        }
    }

    // ── direct use ──

    @Test
    void directMethodWorksWithoutRegisteringFirst() {
        runJenkinsfile('direct-discord.Jenkinsfile', [:])

        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl?.contains('Revision: abc123')
    }

    @Test
    void failedStageStillAlertsAndCleansUp() {
        batHandler = { Map args ->
            if (args.script.contains('cmake --build')) throw new Exception('compile error')
            args.returnStdout ? '' : 0
        }
        binding.setVariable('params', CMAKE_PARAMS)

        try {
            runScript('test/resources/jenkinsfiles/git-cmake-run.Jenkinsfile')
            assert false, 'expected the build to fail'
        } catch (Exception e) {
            assert e.message == 'compile error'
        }

        assert binding.getVariable('currentBuild').result == 'FAILURE'
        def curl = batScripts().find { it.startsWith('curl -X POST') }
        assert curl?.contains('BUILD FAILED')
        assert helper.callStack.any { it.methodName == 'cleanWs' }
    }
}
