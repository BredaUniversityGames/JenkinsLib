// A direct-use method without discord.alert() first, outside stages { }.
@Library('JenkinsLib') _

discord.send([status: 'SUCCESS', jobName: 'Game', buildNum: '7', buildUrl: 'https://jenkins.example/job/Game/7/',
              config: 'Debug', platform: 'x64', revision: 'abc123'],
             'https://discord.example/webhook')
