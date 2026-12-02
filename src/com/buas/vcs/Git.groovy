package com.buas.vcs

import com.buas.Params
import com.buas.Settings

/**
 * Git/GitHub VCS module.
 * Uses Jenkins Git plugin steps.
 */
class Git implements Serializable {
    def steps
    private static final NO_PROMPT_ENV = ['GIT_TERMINAL_PROMPT=0', 'GIT_ASKPASS=']

    Git(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        def branches = listBranches(p.value('GIT_REPO_URL', ''), p.value('GIT_CREDENTIALS_ID', ''), p.value('GIT_BRANCH', ''))
        return [
            p.str('GIT_REPO_URL', '', 'Git repository URL'),
            // listBranches already put the previous or overridden branch first
            Params.param('choice', [name: 'GIT_BRANCH', choices: branches, description: 'Git branch to build']),
            p.cred('GIT_CREDENTIALS_ID', 'com.cloudbees.plugins.credentials.common.StandardCredentials',
                'Git credential (leave empty for public repos)', false)
        ]
    }

    def execute(Map params, Map ctx) {
        checkout(
            url:           params.GIT_REPO_URL,
            branch:        params.GIT_BRANCH,
            credentialsId: params.GIT_CREDENTIALS_ID
        )
        ctx.vcsType = 'Git'
        ctx.revision = getCommitHash()
    }

    private List<String> listBranches(String repoUrl, String credentialsId, String defaultBranch) {
        if (!repoUrl) {
            return [defaultBranch ?: 'main']
        }
        try {
            def headOutput = ''
            def branchOutput = ''
            steps.node(Settings.agent) {
                steps.withEnv(NO_PROMPT_ENV) {
                    if (credentialsId) {
                        steps.withCredentials([steps.gitUsernamePassword(
                                credentialsId: credentialsId,
                                gitToolName: 'Default')]) {
                            headOutput = steps.bat(script: "@git ls-remote --symref ${repoUrl} HEAD", returnStdout: true)
                            branchOutput = steps.bat(script: "@git ls-remote --heads ${repoUrl}", returnStdout: true)
                        }
                    } else {
                        headOutput = steps.bat(script: "@git ls-remote --symref ${repoUrl} HEAD", returnStdout: true)
                        branchOutput = steps.bat(script: "@git ls-remote --heads ${repoUrl}", returnStdout: true)
                    }
                }
            }
            // Detect the remote default branch from symref output
            def remoteDefault = defaultBranch
            def symrefMatch = (headOutput =~ /ref: refs\/heads\/(\S+)\s+HEAD/)
            if (symrefMatch) {
                remoteDefault = symrefMatch[0][1]
            }
            def branches = branchOutput.trim().readLines()
                .collect { it.replaceAll(/.*refs\/heads\//, '') }
                .findAll { it }
                .sort()
            if (!branches) {
                return [remoteDefault]
            }
            // Move the remote default branch to the top, then the previous
            // selection above it so the user's choice is preserved.
            if (branches.contains(remoteDefault)) {
                branches.remove(remoteDefault)
                branches.add(0, remoteDefault)
            }
            if (defaultBranch && defaultBranch != remoteDefault && branches.contains(defaultBranch)) {
                branches.remove(defaultBranch)
                branches.add(0, defaultBranch)
            }
            return branches
        } catch (Exception e) {
            steps.echo "Warning: could not list branches for ${repoUrl}: ${e.message}"
            return [defaultBranch ?: 'main']
        }
    }

    def checkout(Map config) {
        def url = config.url
        def branch = config.branch ?: 'main'
        def credentialsId = config.credentialsId ?: ''

        def remoteConfig = [url: url]
        if (credentialsId) {
            remoteConfig.credentialsId = credentialsId
        }
        steps.withEnv(NO_PROMPT_ENV) {
            steps.checkout steps.scmGit(
                branches: [[name: "*/${branch}"]],
                userRemoteConfigs: [remoteConfig],
                extensions: [
                    steps.submodule(depth: 1, parentCredentials: true,
                        recursiveSubmodules: true, shallow: true),
                    steps.cloneOption(shallow: true, depth: 1)
                ]
            )
        }
    }

    def getCommitHash() {
        return steps.bat(script: '@git rev-parse HEAD', returnStdout: true).trim().split('\n').last().trim()
    }

    def getCommitMessage() {
        return steps.bat(script: '@git log -1 --pretty=format:%%s', returnStdout: true).trim().split('\n').last().trim()
    }

    /**
     * Fetch a single file from the remote without a full checkout.
     * Shallow-clones into a temp directory, reads the file via git show, then cleans up.
     */
    String fetchFile(Map config) {
        def path   = config.path
        def url    = config.url
        def credId = config.credentialsId ?: ''
        def branch = config.branch ?: 'main'

        def content = ''
        steps.withEnv(NO_PROMPT_ENV) {
            // The workspace's own temp folder (<workspace>@tmp), so jobs on the
            // same agent never share it (%TEMP%\git_fetch_<build> could collide)
            def tmpDir     = "${steps.pwd(tmp: true)}\\git_fetch"
            def cloneCmd   = "@git clone --depth 1 --no-checkout -b ${branch} \"${url}\" \"${tmpDir}\" 2>nul"
            def showCmd    = "@cd /d \"${tmpDir}\" && git show HEAD:${path}"
            def cleanupCmd = "@cd /d \"%TEMP%\" && if exist \"${tmpDir}\" rmdir /s /q \"${tmpDir}\" 2>nul"
            try {
                if (credId) {
                    steps.withCredentials([steps.gitUsernamePassword(
                            credentialsId: credId,
                            gitToolName: 'Default')]) {
                        steps.bat(script: cloneCmd, returnStatus: true)
                        content = steps.bat(script: showCmd, returnStdout: true).trim()
                    }
                } else {
                    steps.bat(script: cloneCmd, returnStatus: true)
                    content = steps.bat(script: showCmd, returnStdout: true).trim()
                }
            } finally {
                steps.bat(script: cleanupCmd, returnStatus: true)
            }
        }
        return content
    }
}
