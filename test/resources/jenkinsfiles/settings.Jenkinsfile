// Pipeline-wide settings in front of the body.
@Library('JenkinsLib') _

stages(agent: 'Win-GPU', workspaceRoot: 'D:\\Builds') {
    git.sync()
    cmake.build()
}
