package com.buas.build

import com.buas.Params

/**
 * Visual Studio / MSBuild module.
 * Testing supports CTest and GoogleTest frameworks.
 */
class VS implements Serializable {
    def steps

    VS(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('VS_MSBUILD_PATH', '', 'Path to MSBuild.exe'),
            p.str('VS_PROJECT_PATH', '', 'Path to .sln or .vcxproj file'),
            p.str('VS_CONFIG', 'Debug', 'VS build configuration'),
            p.str('VS_PLATFORM', 'x64', 'VS target platform')
        ]
    }

    def testPipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.choice('VS_TEST_FRAMEWORK', ['CTest', 'GoogleTest'], 'VS test framework to use'),
            p.str('VS_TEST_EXECUTABLE', '', 'Path to test executable (GoogleTest) or CTest build dir')
        ]
    }

    def executeTest(Map params, Map ctx) {
        def framework = params.VS_TEST_FRAMEWORK
        def executable = params.VS_TEST_EXECUTABLE
        def buildConfig = ctx.buildConfig ?: params.VS_CONFIG ?: 'Debug'
        def resultsDir = "${steps.env.WORKSPACE}\\TestResults"

        steps.bat(label: "Create test results directory", script: "if not exist \"${resultsDir}\" mkdir \"${resultsDir}\"")

        switch (framework) {
            case 'CTest':
                def result = steps.bat(label: "Run CTest",
                    script: "cd /d \"${executable}\" && ctest -C ${buildConfig} --output-on-failure --output-junit \"${resultsDir}\\ctest_results.xml\"",
                    returnStatus: true)
                steps.junit testResults: 'TestResults/ctest_results.xml', allowEmptyResults: true
                if (result != 0) {
                    steps.unstable "Some CTest tests did not pass!"
                }
                break

            case 'GoogleTest':
                def result = steps.bat(label: "Run GoogleTest",
                    script: "\"${executable}\" --gtest_output=xml:\"${resultsDir}\\gtest_results.xml\"",
                    returnStatus: true)
                steps.junit testResults: 'TestResults/gtest_results.xml', allowEmptyResults: true
                if (result != 0) {
                    steps.unstable "Some GoogleTest tests did not pass!"
                }
                break

            default:
                steps.log.warning("Unknown test framework: ${framework}. Supported: CTest, GoogleTest")
        }
    }

    def execute(Map params, Map ctx) {
        build(
            msbuildPath: params.VS_MSBUILD_PATH,
            projectPath: params.VS_PROJECT_PATH,
            config:      params.VS_CONFIG,
            platform:    params.VS_PLATFORM,
            outputDir:   ctx.outputDir
        )
        ctx.buildConfig = params.VS_CONFIG
        ctx.buildPlatform = params.VS_PLATFORM
        ctx.buildEngine = 'VisualStudio'
    }

    def build(Map config) {
        def msbuildPath = config.msbuildPath
        def projectPath = config.projectPath
        def buildConfig = config.config ?: 'Debug'
        def platform = config.platform ?: 'x64'
        // quiet, minimal, normal, detailed or diagnostic
        def verbosity = config.verbosity ?: 'minimal'
        def outputDir = config.outputDir

        def outDirFlag = outputDir ? ";OutDir=${outputDir}\\${platform}\\" : ''

        steps.bat(label: "Compile VS project",
            script: "CALL \"${msbuildPath}\" \"${projectPath}\" /t:build /p:Configuration=${buildConfig};Platform=${platform}${outDirFlag} -v:${verbosity}")
    }
}
