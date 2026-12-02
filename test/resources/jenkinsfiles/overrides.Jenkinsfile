// Module overrides, used to check how parameter defaults are chosen.
@Library('JenkinsLib') _

stages {
    perforce.sync(P4_HOST: 'ssl:custom:1666')
    // A plain override picks a choice's default; *_CHOICES replaces the list
    ue5.build(UE5_BUILD_CONFIG: 'Shipping', UE5_BUILD_PLATFORM_CHOICES: ['Linux', 'Win64'])
}
