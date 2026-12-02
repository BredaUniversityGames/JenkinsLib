package com.buas.build

import com.buas.testing.StepsStub
import org.junit.Before
import org.junit.Test

class UE5Test {

    StepsStub steps
    UE5 ue5

    static final String REPORT_JSON = '''
    {
      "succeeded": 1,
      "succeededWithWarnings": 1,
      "failed": 1,
      "totalDuration": 12.5,
      "tests": [
        { "testDisplayName": "Passes", "fullTestPath": "Game.Passes", "state": "Success", "entries": [] },
        { "testDisplayName": "Warns", "fullTestPath": "Game.Warns", "state": "Success",
          "entries": [ { "event": { "type": "Warning", "message": "careful" }, "filename": "Warn.cpp", "lineNumber": 3 } ] },
        { "testDisplayName": "Fails", "fullTestPath": "Game.Fails", "state": "Fail",
          "entries": [ { "event": { "type": "Error", "message": "boom" }, "filename": "Fail.cpp", "lineNumber": 7 } ] }
      ]
    }
    '''

    @Before
    void setUp() {
        steps = new StepsStub()
        ue5 = new UE5(steps)
    }

    // ── JUnit conversion ──

    private Node junit() {
        new XmlParser().parseText(ue5.getJUnitXMLFromJSON(REPORT_JSON))
    }

    @Test
    void writesOneTestcasePerTest() {
        def suite = junit()

        assert suite.name() == 'testsuite'
        assert suite.testcase*.@name == ['Passes', 'Warns', 'Fails']
        assert suite.testcase*.@classname == ['Game.Passes', 'Game.Warns', 'Game.Fails']
    }

    @Test
    void failingTestHasFailureWithMessageAndLocation() {
        def failure = junit().testcase.find { it.@name == 'Fails' }.failure[0]

        assert failure.@message == 'boom'
        assert failure.text() == 'Fail.cpp 7'
    }

    @Test
    void warningsAreNotFailures() {
        def warns = junit().testcase.find { it.@name == 'Warns' }
        assert warns.failure.isEmpty()
        assert warns.'system-out'[0].text() == 'Warning: careful (Warn.cpp 3)'
    }

    @Test
    void suiteCountsAllTests() {
        assert junit().@tests == '3'
        assert junit().@failures == '1'
    }

    @Test
    void failedTestWithoutErrorEntriesStillFails() {
        def json = '{"succeeded":0,"failed":1,"tests":[{"testDisplayName":"T","fullTestPath":"G.T","state":"Fail","entries":[]}]}'
        def suite = new XmlParser().parseText(ue5.getJUnitXMLFromJSON(json))
        assert suite.testcase[0].failure[0].@message == 'Test failed'
    }

    @Test
    void xmlEscapeHandlesSpecialAndControlCharacters() {
        assert UE5.xmlEscape('a<b>&"c\'') == 'a&lt;b&gt;&amp;&quot;c&apos;'
        assert UE5.xmlEscape('bad\u0001char') == 'badchar'
        assert UE5.xmlEscape(null) == ''
    }

    @Test
    void junitStaysValidWithSpecialCharactersInMessages() {
        def json = '{"succeeded":0,"failed":1,"totalDuration":1,"tests":[{"testDisplayName":"A<B>","fullTestPath":"G.A",' +
            '"state":"Fail","entries":[{"event":{"type":"Error","message":"expected \\"x\\" & <y>"},"filename":"a.cpp","lineNumber":1}]}]}'
        def suite = new XmlParser().parseText(ue5.getJUnitXMLFromJSON(json))
        assert suite.testcase[0].@name == 'A<B>'
        assert suite.testcase[0].failure[0].@message == 'expected "x" & <y>'
    }

    // ── engine detection ──

    @Test
    void detectsEnginesOnTheAgent() {
        steps.handlers.node = { String label, Closure body ->
            steps.env.UE5_ENGINE_ROOT = 'D:\\Epic'   // node variables exist only inside node()
            body()
        }
        steps.handlers.powershell = { Map args -> '5.5\r\n5.4\r\n\r\n' }

        def param = ue5.pipelineParams().find { it.arguments.name == 'UE5_ENGINE_VERSION' }

        assert steps.callsTo('node')[0].args[0] == 'Windows'
        assert steps.callsTo('libraryResource')[0].args[0] == 'powershell/ue5-list-engines.ps1'
        assert param.symbol == 'choice'
        assert param.arguments.choices == ['5.5', '5.4']
        assert param.arguments.description.contains('D:\\Epic')
    }

    @Test
    void engineVersionIsAStringWhenTheAgentHasNoEngineRoot() {
        def param = ue5.pipelineParams().find { it.arguments.name == 'UE5_ENGINE_VERSION' }

        assert param.symbol == 'string'
        assert steps.callsTo('powershell').isEmpty()
    }

    // ── build commands ──

    private String buildScript(Map config) {
        ue5.build([engineRoot: 'C:\\UE\\UE_5.4', project: 'C:\\ws\\Game.uproject', outputDir: 'C:\\ws\\Output'] + config)
        steps.callsTo('bat')[-1].args[0].script
    }

    @Test
    void buildPackagesAndArchives() {
        def script = buildScript(config: 'Shipping', platform: 'PS5')

        assert script == '"C:\\UE\\UE_5.4\\Engine\\Build\\BatchFiles\\RunUAT.bat" BuildCookRun ' +
            '-Project="C:\\ws\\Game.uproject" -NoP4 -TargetPlatform=PS5 -Platform=PS5 -ClientConfig=Shipping ' +
            '-Cook -Build -Stage -Pak -IoStore -Compressed -Package -Prereqs -Archive -Archivedirectory="C:\\ws\\Output"'
    }

    @Test
    void buildDefaultsToWin64Development() {
        def script = buildScript([:])
        assert script.contains('-Platform=Win64')
        assert script.contains('-ClientConfig=Development')
    }

    @Test
    void cleanBuildAddsCleanFlag() {
        assert buildScript(clean: true).contains(' -Clean')
        assert !buildScript(clean: false).contains('-Clean')
    }

    @Test
    void extraFlagsAreAddedToTheStandardOnes() {
        def script = buildScript(extraFlags: ' -Allmaps -Distribution ')
        assert script.endsWith('-Archivedirectory="C:\\ws\\Output" -Allmaps -Distribution')
        assert script.contains('-Cook -Build')
    }

    @Test
    void buildMethodParameterIsGone() {
        def names = ue5.pipelineParams()*.arguments*.name
        assert !names.contains('UE5_BUILD_METHOD')
        assert !names.contains('UE5_CUSTOM_FLAGS')
        assert names.contains('UE5_EXTRA_FLAGS')
    }

    // ── tests ──

    @Test
    void testsRunTheWin64EditorForEveryTargetPlatform() {
        ue5.runAutomationCommand('RunAll Now', [engineRoot: 'C:\\UE\\UE_5.4', project: 'C:\\ws\\Game.uproject', platform: 'PS5'])

        assert steps.callsTo('bat')[0].args[0].script.startsWith('"C:\\UE\\UE_5.4\\Engine\\Binaries\\Win64\\UnrealEditor-Cmd.exe"')
    }

    @Test
    void testWithoutBuildResolvesTheEngineOnTheAgent() {
        steps.env.UE5_ENGINE_ROOT = 'C:\\UE'
        steps.env.WORKSPACE = 'C:\\ws'
        steps.handlers.readFile = { Map args -> '{"succeeded":1,"failed":0,"tests":[]}' }
        steps.handlers.bat = { Map args -> 0 }   // engine folder found, tests pass

        ue5.executeTest([UE5_ENGINE_VERSION: '5.4', UE5_PROJECT_PATH: 'Game\\Game.uproject', UE5_TEST_MODE: 'RunAll'], [:])

        def run = steps.callsTo('bat').collect { it.args[0].script }.find { it.contains('UnrealEditor-Cmd') }
        assert run.startsWith('"C:\\UE\\UE_5.4\\Engine\\Binaries\\Win64\\UnrealEditor-Cmd.exe" "C:\\ws\\Game\\Game.uproject"')
    }

    // ── engine resolution ──

    @Test
    void resolvesEngineFolderOnAgent() {
        steps.env.UE5_ENGINE_ROOT = 'C:\\UE'
        // First candidate (UE_5.4) missing, second (UE5.4) present
        steps.handlers.bat = { Map args -> args.script.contains('UE_5.4') ? 1 : 0 }

        assert ue5.resolveEnginePath([UE5_ENGINE_VERSION: '5.4']) == 'C:\\UE\\UE5.4'
    }

    @Test
    void engineResolutionRequiresEngineRoot() {
        try {
            ue5.resolveEnginePath([UE5_ENGINE_VERSION: '5.4'])
            assert false, 'expected an error'
        } catch (StepsStub.StepError e) {
            assert e.message.contains('UE5_ENGINE_ROOT')
        }
    }
}
