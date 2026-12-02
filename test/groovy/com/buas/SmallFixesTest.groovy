package com.buas

import com.buas.alert.Discord
import com.buas.build.VS
import com.buas.deploy.Steam
import com.buas.testing.StepsStub
import com.buas.vcs.Git
import org.jenkinsci.plugins.workflow.steps.FlowInterruptedException
import org.junit.Before
import org.junit.Test

/** Phase 3 (#5) fixes that each need only a test or two. */
class SmallFixesTest {

    StepsStub steps

    @Before
    void setUp() {
        steps = new StepsStub()
    }

    // ── Errors ──

    @Test
    void abortIsRecognisedByClassName() {
        assert Errors.isAbort(new FlowInterruptedException())
        assert !Errors.isAbort(new RuntimeException('script returned exit code 1'))
        assert !Errors.isAbort(null)
    }

    // ── Discord ──

    @Test
    void discordTestCountsArePlainIntegers() {
        def counts = Discord.testCounts('{"succeeded":3,"failed":1,"succeededWithWarnings":2}')
        assert counts == [succeeded: 3, failed: 1, warnings: 2]
        assert counts.getClass() == LinkedHashMap   // not JsonSlurper's LazyMap
    }

    @Test
    void discordTestCountsDefaultToZero() {
        assert Discord.testCounts('{}') == [succeeded: 0, failed: 0, warnings: 0]
    }

    // ── VS ──

    private String msbuild(Map config) {
        new VS(steps).build([msbuildPath: 'C:\\MSBuild.exe', projectPath: 'Game.sln'] + config)
        steps.callsTo('bat')[-1].args[0].script
    }

    @Test
    void msbuildVerbosityUsesTheVerbositySwitch() {
        def script = msbuild([:])
        assert script.endsWith(' -v:minimal')
        assert !script.contains('verbosity=')
        assert msbuild(verbosity: 'detailed').endsWith(' -v:detailed')
    }

    @Test
    void msbuildOutDirStaysAProperty() {
        assert msbuild(outputDir: 'C:\\out').contains('/p:Configuration=Debug;Platform=x64;OutDir=C:\\out\\x64\\ -v:minimal')
    }

    // ── Git ──

    @Test
    void gitFetchFileClonesIntoTheWorkspaceTempFolder() {
        steps.handlers.pwd = { Map args -> args.tmp ? 'C:\\ws\\Game@tmp' : 'C:\\ws\\Game' }
        steps.handlers.bat = { Map args -> args.returnStdout ? '{}' : 0 }

        new Git(steps).fetchFile(path: 'CMakePresets.json', url: 'https://example.com/game.git')

        def clone = steps.callsTo('bat').collect { it.args[0].script }.find { it.contains('git clone') }
        assert clone.contains('"C:\\ws\\Game@tmp\\git_fetch"')
    }

    // ── Steam ──

    @Test
    void steamDeployRethrowsAnAbortInsteadOfAskingForAGuardCode() {
        steps.handlers.bat = { Map args -> throw new FlowInterruptedException() }

        try {
            new Steam(steps).tryDeploy('steam-cred', 'steamcmd.exe', 'app.vdf')
            assert false, 'expected the abort to propagate'
        } catch (FlowInterruptedException e) {
            // expected
        }
        assert steps.callsTo('input').isEmpty()
    }

    @Test
    void steamDeployAsksForAGuardCodeWhenLoginFails() {
        def attempts = 0
        steps.handlers.bat = { Map args -> if (attempts++ == 0) throw new Exception('login failed'); 0 }
        steps.handlers.input = { Map args -> '12345' }

        new Steam(steps).tryDeploy('steam-cred', 'steamcmd.exe', 'app.vdf')

        assert steps.callsTo('input').size() == 1
        assert steps.callsTo('bat')[-1].args[0].script.contains('"12345"')
    }
}
