// Calls library code that needs no tools or credentials, so it runs in the
// Groovy sandbox on this PC: anything the sandbox blocks fails this job.
// Use: .\run-local.ps1 sandbox-probe
@Library('JenkinsLibSandbox') _

import com.buas.build.UE5

// run-local.ps1 refreshes parameters first; this job has none of its own
if (params.REFRESH_PARAMETERS) {
    currentBuild.result = 'NOT_BUILT'
    return
}

node('Windows') {
    ws("${env.WORKSPACE}\\probe") {
        deleteDir()
        def ue5 = new UE5(this)

        stage('UE5 JUnit report') {
            def json = '{"succeeded":1,"failed":1,"totalDuration":2.5,"tests":[' +
                '{"testDisplayName":"Passes","fullTestPath":"Game.Passes","state":"Success","entries":[]},' +
                '{"testDisplayName":"Fails <&>","fullTestPath":"Game.Fails","state":"Fail","entries":' +
                '[{"event":{"type":"Error","message":"expected \\"a\\" & <b>"},"filename":"Fail.cpp","lineNumber":7}]}]}'
            writeFile file: 'Logs/UnitTestsReport/junit.xml', text: ue5.getJUnitXMLFromJSON(json)
            // One failing test is expected; keep the probe green
            junit testResults: 'Logs/UnitTestsReport/junit.xml', skipMarkingBuildUnstable: true
        }

        stage('Errors.isAbort') {
            if (com.buas.Errors.isAbort(new Exception('not an abort'))) {
                error('a plain exception was seen as an abort')
            }
        }

        stage('UE5 match BuildId') {
            // A fake engine and project with one plugin
            writeFile file: 'Engine/Engine/Plugins/Animation/LiveLink/Binaries/Win64/UnrealEditor.modules',
                text: '{"BuildId":"engine-123","Modules":{"LiveLink":"UnrealEditor-LiveLink.dll"}}'
            writeFile file: 'Project/Plugins/MyPlugin/Binaries/Win64/UnrealEditor.modules',
                text: '{"BuildId":"old-456","Modules":{"MyPlugin":"UnrealEditor-MyPlugin.dll"}}'
            ue5.matchBuildId("${pwd()}\\Engine", "${pwd()}\\Project")
            def patched = readFile('Project/Plugins/MyPlugin/Binaries/Win64/UnrealEditor.modules')
            if (!patched.contains('engine-123')) {
                error("BuildId not patched: ${patched}")
            }
        }
    }
}

// Opens its own node, so it runs outside the one above
stage('UE5 engine detection') {
    echo "Engine versions on the agent: ${new UE5(this).detectEngines()}"
}
