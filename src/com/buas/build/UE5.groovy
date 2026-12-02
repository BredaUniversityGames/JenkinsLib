package com.buas.build

import com.buas.Params
import com.buas.Scripts
import com.buas.Settings
import groovy.json.JsonSlurper

/**
 * UE5 Build and Test module.
 * Packages with RunUAT BuildCookRun (UE5_EXTRA_FLAGS adds flags) and runs
 * automation tests with UnrealEditor-Cmd.
 */
class UE5 implements Serializable {
    def steps

    UE5(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('UE5_PROJECT_PATH', '', 'Relative path to .uproject file (from workspace root)'),
            engineVersionParam(p),
            p.str('UE5_EXTRA_FLAGS', '',
                'Extra RunUAT BuildCookRun flags, added to the standard ones (e.g. -Allmaps -Distribution)'),
            p.choice('UE5_BUILD_CONFIG', ['Development', 'Shipping', 'DebugGame', 'Debug', 'Test'], 'Build configuration'),
            p.choice('UE5_BUILD_PLATFORM', ['Win64', 'Linux', 'PS5'], 'Target platform'),
            p.bool('UE5_MATCH_BUILD_ID', false,
                'Patch project plugin BuildIds to match the engine (required for precompiled engines)'),
            p.bool('UE5_CLEAN_BUILD', false, 'Force a clean build (removes intermediate files before building)')
        ]
    }

    def testPipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.choice('UE5_TEST_MODE', ['RunAll', 'RunNamed', 'RunFiltered'], 'UE5 test execution mode'),
            p.str('UE5_TEST_NAMES', '', 'Semicolon-separated test names (for RunNamed mode)'),
            p.choice('UE5_TEST_FILTER', ['Product', 'Smoke', 'Engine', 'Stress', 'Perf'],
                'Test filter category (for RunFiltered mode)')
        ]
    }

    private def engineVersionParam(Params p) {
        def engines = detectEngines()
        if (engines.versions) {
            return p.choice('UE5_ENGINE_VERSION', engines.versions, "Detected UE5 versions in ${engines.root}")
        }
        return p.str('UE5_ENGINE_VERSION', '', 'UE5 engine version (e.g. 5.3). Set UE5_ENGINE_ROOT env var on the node.')
    }

    /**
     * The engine versions installed on an agent, from its UE5_ENGINE_ROOT
     * node variable. Runs on the agent: the controller has neither.
     */
    private Map detectEngines() {
        def root = null
        def output = ''
        steps.node(Settings.agent) {
            root = steps.env.UE5_ENGINE_ROOT
            if (root) {
                output = Scripts.run(steps, 'ue5-list-engines.ps1', [:],
                    label: 'Detect UE5 engine versions', returnStdout: true)
            }
        }
        return [root: root, versions: parseLines(output)]
    }

    @NonCPS
    private static List parseLines(String output) {
        return (output ?: '').split('\\r?\\n').collect { it.trim() }.findAll { it }
    }

    private String resolveEnginePath(Map params) {
        def version = params.UE5_ENGINE_VERSION
        def engineRoot = steps.env.UE5_ENGINE_ROOT
        if (!engineRoot) {
            steps.error("UE5_ENGINE_ROOT environment variable is not set. Configure it in Manage Jenkins > Nodes > (node) > Environment variables.")
        }
        if (!version) {
            steps.error("UE5_ENGINE_VERSION is not set. Select an engine version or configure UE5_ENGINE_ROOT for auto-detection.")
        }

        def candidates = ["UE_${version}", "UE${version}"]
        for (name in candidates) {
            def path = "${engineRoot}\\${name}"
            if (steps.bat(script: "if exist \"${path}\\Engine\\Build\\BatchFiles\\RunUAT.bat\" (exit /b 0) else (exit /b 1)",
                          label: "Verify UE5 ${version} on agent", returnStatus: true) == 0) {
                return path
            }
        }

        steps.error("UE5 engine version '${version}' not found on this agent. " +
                     "Expected one of: ${candidates.collect { "${engineRoot}\\${it}" }.join(', ')}. " +
                     "Ask an administrator to install UE ${version} on this node.")
        return null
    }

    def execute(Map params, Map ctx) {
        def engineRoot = resolveEnginePath(params)
        def projectPath = "${steps.env.WORKSPACE}\\${params.UE5_PROJECT_PATH}"

        steps.lock(resource: "ue5-build-${steps.env.NODE_NAME}") {
            if (params.UE5_MATCH_BUILD_ID) {
                def projectDir = projectPath.substring(0,
                    projectPath.lastIndexOf('\\'))
                matchBuildId(engineRoot, projectDir)
            }

            build(
                engineRoot:  engineRoot,
                project:     projectPath,
                config:      params.UE5_BUILD_CONFIG,
                platform:    params.UE5_BUILD_PLATFORM,
                outputDir:   ctx.outputDir,
                extraFlags:  params.UE5_EXTRA_FLAGS,
                clean:       params.UE5_CLEAN_BUILD
            )
        }

        ctx.buildConfig = params.UE5_BUILD_CONFIG
        ctx.buildPlatform = params.UE5_BUILD_PLATFORM
        ctx.engineRoot = engineRoot
        ctx.projectPath = projectPath
        ctx.buildEngine = 'UE5'
    }

    def build(Map config) {
        def engineRoot = config.engineRoot
        def project = config.project
        def buildConfig = config.config ?: 'Development'
        def platform = config.platform ?: 'Win64'
        def outputDir = config.outputDir

        // One command for Blueprint-only and C++ projects: -Build compiles the
        // game's C++ only when the project has a Source folder.
        def args = [
            "\"${engineRoot}\\Engine\\Build\\BatchFiles\\RunUAT.bat\"", 'BuildCookRun',
            "-Project=\"${project}\"", '-NoP4',
            "-TargetPlatform=${platform}", "-Platform=${platform}", "-ClientConfig=${buildConfig}",
            '-Cook', '-Build', '-Stage', '-Pak', '-IoStore', '-Compressed', '-Package', '-Prereqs',
            '-Archive', "-Archivedirectory=\"${outputDir}\""
        ]
        if (config.clean) {
            args << '-Clean'
        }
        if (config.extraFlags?.trim()) {
            args << config.extraFlags.trim()
        }

        steps.bat(label: "Package UE5 project (${platform} ${buildConfig})", script: args.join(' '))
    }

    private void matchBuildId(String engineRoot, String projectDir) {
        Scripts.run(steps, 'ue5-match-build-id.ps1',
            [UE5_ENGINE_DIR: engineRoot, UE5_PROJECT_DIR: projectDir],
            label: 'Patch plugin BuildIds to match engine')
    }

    def executeTest(Map params, Map ctx) {
        // ue5.build() sets these; without it, resolve them like build does
        runTests(
            engineRoot: ctx.engineRoot ?: resolveEnginePath(params),
            project:    ctx.projectPath ?: "${steps.env.WORKSPACE}\\${params.UE5_PROJECT_PATH}",
            mode:       params.UE5_TEST_MODE,
            testNames:  params.UE5_TEST_NAMES,
            testFilter: params.UE5_TEST_FILTER,
            config:     ctx.buildConfig ?: params.UE5_BUILD_CONFIG,
            platform:   ctx.buildPlatform ?: params.UE5_BUILD_PLATFORM
        )

        def testJson = getTestResults()
        def junitXml = getJUnitXMLFromJSON(testJson)
        steps.writeFile file: 'Logs/UnitTestsReport/junit.xml', text: junitXml
        steps.junit testResults: 'Logs/UnitTestsReport/junit.xml', allowEmptyResults: true

        ctx.testResults = testJson
    }

    def runTests(Map config) {
        def mode = config.mode ?: 'RunAll'

        switch (mode) {
            case 'RunAll':
                runAutomationCommand('RunAll Now', config)
                break
            case 'RunNamed':
                def names = config.testNames?.split(';')?.join('+') ?: ''
                if (!names) {
                    steps.log.warning("No test names specified for RunNamed mode")
                    return
                }
                runAutomationCommand("RunTests Now ${names}", config)
                break
            case 'RunFiltered':
                def testFilter = config.testFilter ?: 'Product'
                def validFilters = ['Engine', 'Smoke', 'Stress', 'Perf', 'Product']
                if (validFilters.contains(testFilter)) {
                    runAutomationCommand("RunFilter Now ${testFilter}", config)
                } else {
                    steps.log.error("Invalid test filter '${testFilter}'. Valid filters: ${validFilters.join(', ')}")
                }
                break
            default:
                steps.log.error("Unknown test mode: ${mode}. Valid modes: RunAll, RunNamed, RunFiltered")
        }
    }

    def runAutomationCommand(String testCommand, Map config) {
        def engineRoot = config.engineRoot
        def project = config.project
        def buildConfig = config.config ?: 'Development'
        def platform = config.platform ?: 'Win64'

        // The editor runs on the Windows agent whatever the target platform is
        steps.log("Running tests: ${testCommand} in ${buildConfig} for ${platform}")
        def result = steps.bat(label: "Run UE5 Automation Tests",
            script: "\"${engineRoot}\\Engine\\Binaries\\Win64\\UnrealEditor-Cmd.exe\" " +
                    "\"${project}\" -stdout -fullstdlogoutput -buildmachine -nullrhi " +
                    "-unattended -NoPause -NoSplash -NoSound " +
                    "-ExecCmds=\"Automation ${testCommand};Quit\" " +
                    "-ReportExportPath=\"${steps.env.WORKSPACE}\\Logs\\UnitTestsReport\"",
            returnStatus: true)

        if (result != 0) {
            steps.unstable "Some tests did not pass!"
        }
    }

    def getTestResults() {
        def json = steps.readFile file: 'Logs/UnitTestsReport/index.json', encoding: "UTF-8"
        json = json.replace("\uFEFF", "")
        return json
    }

    /** Converts UE5's automation report (index.json) to a JUnit XML string. */
    @NonCPS
    def getJUnitXMLFromJSON(String jsonContent) {
        def j = new JsonSlurper().parseText(jsonContent)

        // Plain strings: the sandbox blocks groovy.xml.MarkupBuilder
        def lines = []
        lines.add('<?xml version="1.0" encoding="utf-8"?>')
        def total = (j.succeeded ?: 0) + (j.succeededWithWarnings ?: 0) + (j.failed ?: 0)
        lines.add('<testsuite' + attr('tests', total) + attr('failures', j.failed ?: 0) +
            attr('time', j.totalDuration) + '>')
        for (test in j.tests) {
            lines.add('  <testcase' + attr('name', test.testDisplayName) + attr('classname', test.fullTestPath) +
                attr('status', test.state) + '>')
            // Only errors fail a test; warnings and other entries go to system-out
            def errors = (test.entries ?: []).findAll { it.event?.type == 'Error' }
            def others = (test.entries ?: []).findAll { it.event?.type != 'Error' }
            for (entry in errors) {
                lines.add('    <failure' + attr('message', entry.event.message) + attr('type', entry.event.type) + '>' +
                    xmlEscape(entry.filename + ' ' + entry.lineNumber) + '</failure>')
            }
            if (!errors && test.state == 'Fail') {
                lines.add('    <failure' + attr('message', 'Test failed') + attr('type', 'Fail') + '/>')
            }
            if (others) {
                def text = others.collect { e ->
                    (e.event?.type ?: 'Info') + ': ' + e.event?.message + ' (' + e.filename + ' ' + e.lineNumber + ')'
                }.join('\n')
                lines.add('    <system-out>' + xmlEscape(text) + '</system-out>')
            }
            lines.add('  </testcase>')
        }
        lines.add('</testsuite>')
        return lines.join('\n') + '\n'
    }

    @NonCPS
    private static String attr(String name, value) {
        return ' ' + name + '="' + xmlEscape(value) + '"'
    }

    /** Escapes text for XML content and attributes; drops characters XML 1.0 can't hold. */
    @NonCPS
    static String xmlEscape(value) {
        return (value == null ? '' : value.toString())
            .replace('&', '&amp;')
            .replace('<', '&lt;')
            .replace('>', '&gt;')
            .replace('"', '&quot;')
            .replace("'", '&apos;')
            .replaceAll('[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]', '')
    }

    def fixupRedirects(Map config) {
        def engineRoot = config.engineRoot
        def project = config.project

        // The editor is always the Win64 build (config.platform is ignored)
        steps.bat(label: "Fix up redirectors in UE5 project",
            script: "\"${engineRoot}\\Engine\\Binaries\\Win64\\UnrealEditor.exe\" \"${project}\" " +
                    "-run=ResavePackages -fixupredirects -autocheckout -projectonly -unattended -stdout")
    }
}
