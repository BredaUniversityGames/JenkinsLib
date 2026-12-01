package com.buas.build

import com.buas.Params
import groovy.json.JsonSlurper
import groovy.xml.MarkupBuilder

/**
 * UE5 Build and Test module.
 * Supports three build methods: Blueprint, Precompiled, Custom.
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
            p.choice('UE5_BUILD_METHOD', ['Blueprint', 'Precompiled', 'Custom'], 'UE5 build method'),
            p.str('UE5_CUSTOM_FLAGS', '-Cook -Allmaps -Build -Stage -Pak -Rocket -Prereqs -Package',
                'Custom RunUAT flags (only for Custom build method)'),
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
        def engineRoot = steps.env.UE5_ENGINE_ROOT
        if (engineRoot) {
            def versions = detectEngines(engineRoot)
            if (versions) {
                return p.choice('UE5_ENGINE_VERSION', versions, "Detected UE5 versions in ${engineRoot}")
            }
        }
        return p.str('UE5_ENGINE_VERSION', '', 'UE5 engine version (e.g. 5.3). Set UE5_ENGINE_ROOT env var on the node.')
    }

    @NonCPS
    private static List detectEngines(String engineRoot) {
        def root = new File(engineRoot)
        if (!root.isDirectory()) { return [] }
        return root.listFiles()
            .findAll { dir ->
                dir.isDirectory() &&
                new File(dir, 'Engine\\Build\\BatchFiles\\RunUAT.bat').exists()
            }
            .collect { dir ->
                def m = (dir.name =~ /^UE_?(.+)$/)
                m.matches() ? m[0][1] : dir.name
            }
            .sort()
            .reverse()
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
                method:      params.UE5_BUILD_METHOD,
                customFlags: params.UE5_CUSTOM_FLAGS,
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
        def method = config.method ?: 'Blueprint'
        def customFlags = config.customFlags ?: '-Cook -Allmaps -Build -Stage -Pak -Rocket -Prereqs -Package -crashreporter'
        def cleanFlag = config.clean ? '-Clean' : ''

        switch (method) {
            case 'Blueprint':
                steps.bat(label: "Package UE5 Blueprint project",
                    script: "\"${engineRoot}\\Engine\\Build\\BatchFiles\\RunUAT.bat\" BuildCookRun " +
                            "-Project=\"${project}\" -NoP4 -Distribution " +
                            "-TargetPlatform=${platform} -Platform=${platform} " +
                            "-ClientConfig=${buildConfig} -ServerConfig=${buildConfig} " +
                            "-Cook -Allmaps -Build -Stage -Pak -Archive " +
                            "-Archivedirectory=\"${outputDir}\" -Rocket -Prereqs -Package ${cleanFlag}")
                break

            case 'Precompiled':
                steps.bat(label: "Package UE5 Precompiled project",
                    script: "\"${engineRoot}\\Engine\\Build\\BatchFiles\\RunUAT.bat\" BuildCookRun " +
                            "-Project=\"${project}\" -NoP4 " +
                            "-nocompileeditor -skipbuildeditor " +
                            "-TargetPlatform=${platform} -Platform=${platform} " +
                            "-ClientConfig=${buildConfig} " +
                            "-Cook -Build -Stage -Pak -Archive " +
                            "-Archivedirectory=\"${outputDir}\" -Rocket -Prereqs " +
                            "-iostore -compressed -Package -nocompile -nocompileuat ${cleanFlag}")
                break

            case 'Custom':
                steps.bat(label: "Package UE5 Custom project",
                    script: "\"${engineRoot}\\Engine\\Build\\BatchFiles\\RunUAT.bat\" BuildCookRun " +
                            "-Project=\"${project}\" -NoP4 -Distribution " +
                            "-TargetPlatform=${platform} -Platform=${platform} " +
                            "-ClientConfig=${buildConfig} -ServerConfig=${buildConfig} " +
                            "-Archive -Archivedirectory=\"${outputDir}\" ${customFlags} ${cleanFlag}")
                break

            default:
                steps.error("Unknown UE5 build method: ${method}. Valid methods: Blueprint, Precompiled, Custom")
        }
    }

    private void matchBuildId(String engineRoot, String projectDir) {
        def escEngineRoot = engineRoot.replace("'", "''")
        def escProjectDir = projectDir.replace("'", "''")

        steps.powershell(label: 'Patch plugin BuildIds to match engine', script:
            "\$engineRoot = '${escEngineRoot}'\n" +
            "\$projectDir = '${escProjectDir}'\n" +
            '''
$ErrorActionPreference = 'Stop'
$sourceFile = Join-Path $engineRoot 'Engine\\Plugins\\Animation\\LiveLink\\Binaries\\Win64\\UnrealEditor.modules'
$sourceBuildId = (Get-Content $sourceFile -Raw | ConvertFrom-Json).BuildId
Write-Output "Engine BuildId: $sourceBuildId"

$count = 0
Get-ChildItem -Path $projectDir -Recurse -Filter 'UnrealEditor.modules' |
    Where-Object { $_.FullName -replace '\\\\','/' -match '.*/Plugins/.*/Binaries/Win64/UnrealEditor\\.modules' } |
    ForEach-Object {
        $file = $_.FullName
        Set-ItemProperty -Path $file -Name IsReadOnly -Value $false
        $data = Get-Content $file -Raw | ConvertFrom-Json
        $data.BuildId = $sourceBuildId
        $data | ConvertTo-Json -Compress | Set-Content $file -NoNewline
        Write-Output "Patched: $file"
        $count++
    }

Write-Output "Patched $count .modules file(s)"
''')
    }

    def executeTest(Map params, Map ctx) {
        runTests(
            engineRoot: ctx.engineRoot ?: params.UE5_ENGINE_ROOT,
            project:    ctx.projectPath ?: params.UE5_PROJECT_PATH,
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

        steps.log("Running tests: ${testCommand} in ${buildConfig} on ${platform}")
        def result = steps.bat(label: "Run UE5 Automation Tests",
            script: "\"${engineRoot}\\Engine\\Binaries\\${platform}\\UnrealEditor-Cmd.exe\" " +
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

    @NonCPS
    def getJUnitXMLFromJSON(String jsonContent) {
        def j = new JsonSlurper().parseText(jsonContent)

        def sw = new StringWriter()
        def builder = new MarkupBuilder(sw)

        builder.doubleQuotes = true
        builder.mkp.xmlDeclaration version: "1.0", encoding: "utf-8"

        builder.testsuite(tests: j.succeeded + j.failed, failures: j.failed, time: j.totalDuration) {
            for (test in j.tests) {
                builder.testcase(name: test.testDisplayName, classname: test.fullTestPath, status: test.state) {
                    for (entry in test.entries) {
                        builder.failure(message: entry.event.message, type: entry.event.type, entry.filename + " " + entry.lineNumber)
                    }
                }
            }
        }

        return sw.toString()
    }

    def fixupRedirects(Map config) {
        def engineRoot = config.engineRoot
        def project = config.project
        def platform = config.platform ?: 'Win64'

        steps.bat(label: "Fix up redirectors in UE5 project",
            script: "\"${engineRoot}\\Engine\\Binaries\\${platform}\\UnrealEditor.exe\" \"${project}\" " +
                    "-run=ResavePackages -fixupredirects -autocheckout -projectonly -unattended -stdout")
    }
}
