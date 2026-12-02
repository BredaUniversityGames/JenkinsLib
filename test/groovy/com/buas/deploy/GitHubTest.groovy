package com.buas.deploy

import com.buas.testing.StepsStub
import org.junit.Before
import org.junit.Test

class GitHubTest {

    StepsStub steps
    GitHub github

    @Before
    void setUp() {
        steps = new StepsStub()
        github = new GitHub(steps)
    }

    // ── bumpVersion ──

    @Test
    void bumpsPatchByDefault() {
        assert GitHub.bumpVersion('v1.2.3', 'patch') == 'v1.2.4'
        assert GitHub.bumpVersion('v1.2.3', 'unknown') == 'v1.2.4'
    }

    @Test
    void bumpsMinorAndResetsPatch() {
        assert GitHub.bumpVersion('v1.2.3', 'minor') == 'v1.3.0'
    }

    @Test
    void bumpsMajorAndResetsMinorAndPatch() {
        assert GitHub.bumpVersion('v1.2.3', 'major') == 'v2.0.0'
    }

    @Test
    void fillsInMissingVersionParts() {
        assert GitHub.bumpVersion('v1', 'patch') == 'v1.0.1'
        assert GitHub.bumpVersion('1.2', 'patch') == 'v1.2.1'
    }

    @Test
    void handlesPreReleaseTags() {
        assert GitHub.bumpVersion('v1.2.3-rc1', 'patch') == 'v1.2.4'
        assert GitHub.bumpVersion('v1.2.3+build5', 'minor') == 'v1.3.0'
        assert GitHub.bumpVersion('v2.0.0-beta.2', 'major') == 'v3.0.0'
    }

    // ── computeVersion ──

    @Test
    void computeVersionBumpsLatestTag() {
        steps.handlers.bat = { Map args -> args.returnStdout ? 'v1.10.0\nv1.9.0\n' : 0 }
        def ctx = [:]

        github.computeVersion([GH_VERSION_BUMP: 'minor'], ctx)

        assert ctx.version == 'v1.11.0'
        assert ctx.latestTag == 'v1.10.0'
        assert steps.env.BUILD_VERSION == 'v1.11.0'
    }

    @Test
    void computeVersionStartsAtV010WithoutTags() {
        steps.handlers.bat = { Map args -> args.returnStdout ? '' : 0 }
        def ctx = [:]

        github.computeVersion([:], ctx)

        assert ctx.version == 'v0.1.0'
        assert ctx.latestTag == ''
    }

    // ── generateChangelog ──

    private void stubLog(String log) {
        steps.handlers.bat = { Map args -> args.returnStdout ? log : 0 }
    }

    @Test
    void changelogKeepsOnlyConventionalCommits() {
        stubLog('- feat: add zip\n- Merge branch dev\n- fix: chunk size\n- tweak stuff')

        assert github.generateChangelog('v1.0.0') == "## What's Changed\n- feat: add zip\n- fix: chunk size"
    }

    @Test
    void changelogFallsBackWhenNothingMatches() {
        stubLog('- tweak stuff')

        assert github.generateChangelog(null) == "## What's Changed\n- New release"
    }

    @Test
    void changelogIsCappedAt20Entries() {
        stubLog((1..30).collect { "- fix: item ${it}" }.join('\n'))

        assert github.generateChangelog('v1.0.0').readLines().size() == 1 + 20
    }

    @Test
    void changelogKeepsScopedAndBreakingCommits() {
        stubLog('- fix(gdrive): chunk size\n- feat!: new API\n- feat(api)!: drop v1\n- fixup stuff')

        assert github.generateChangelog('v1.0.0') ==
            "## What's Changed\n- fix(gdrive): chunk size\n- feat!: new API\n- feat(api)!: drop v1"
    }

    // ── release ──

    private String releaseCommand(Map config) {
        steps.handlers.bat = { Map args ->
            if (!args.returnStdout) return 0
            if (args.script.contains('rev-parse')) return 'abc123def\n'
            return 'https://github.com/Team/Game.git\n'
        }
        github.release([credentialsId: 'gh', version: 'v1.2.0'] + config)
        steps.callsTo('bat').collect { it.args[0].script }.find { it.contains('gh release create') }
    }

    @Test
    void releaseTagsTheBuiltCommit() {
        def cmd = releaseCommand([:])

        assert cmd.contains('--target "abc123def"')
        assert cmd.contains('--repo "Team/Game"')
    }

    @Test
    void releaseUsesAGivenTarget() {
        assert releaseCommand(target: 'feedbeef').contains('--target "feedbeef"')
    }

    // ── createRelease ──

    @Test
    void createReleaseRequiresVersion() {
        try {
            github.createRelease([GH_CREDENTIALS_ID: 'gh'], [:])
            assert false, 'expected an error'
        } catch (StepsStub.StepError e) {
            assert e.message.contains('github.version()')
        }
    }
}
