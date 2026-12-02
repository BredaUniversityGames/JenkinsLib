package com.buas.deploy

import com.buas.Errors
import com.buas.Params

/**
 * Steam deployment via SteamCMD.
 * Handles VDF manifest generation, SteamGuard authentication, and upload.
 */
class Steam implements Serializable {
    def steps

    Steam(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('STEAM_CREDENTIAL', '', 'Jenkins credential ID for Steam (username/password)'),
            p.str('STEAM_CMD_PATH', '', 'Path to steamcmd.exe'),
            p.str('STEAM_APP_ID', '', 'Steam App ID'),
            p.str('STEAM_DEPOT_ID', '', 'Steam Depot ID'),
            p.str('STEAM_BRANCH', '', 'Steam branch to set live (leave empty for none)')
        ]
    }

    def execute(Map params, Map ctx) {
        deploy(
            credential:   params.STEAM_CREDENTIAL,
            steamCmdPath: params.STEAM_CMD_PATH,
            appId:        params.STEAM_APP_ID,
            depotId:      params.STEAM_DEPOT_ID,
            contentRoot:  ctx.outputDir,
            platform:     ctx.buildPlatform ?: 'Win64',
            branch:       params.STEAM_BRANCH
        )
    }

    def deploy(Map config) {
        def credential = config.credential
        def steamCmdPath = config.steamCmdPath
        def appId = config.appId
        def depotId = config.depotId
        def contentRoot = config.contentRoot
        def platform = config.platform ?: 'Win64'
        def branch = config.branch ?: ''
        def description = config.description ?: "Jenkins Build #${steps.env.BUILD_NUMBER}"
        def isPreview = config.isPreview ?: false
        def outputDir = config.outputDir ?: 'output'
        def exclude = config.exclude ?: '*.pdb'

        def platformDir = steps.utilWin.platformOutputDir(platform)

        createDepotManifest(
            depotId: depotId,
            contentRoot: contentRoot,
            localPath: '*',
            depotPath: '.',
            isRecursive: true,
            exclude: exclude
        )

        createAppManifest(
            appId: appId,
            depotId: depotId,
            contentRoot: contentRoot,
            description: description,
            isPreview: isPreview,
            localContentPath: platformDir,
            branch: branch,
            outputDir: outputDir
        )

        def appManifest = "app_build_${appId}.vdf"
        tryDeploy(credential, steamCmdPath, appManifest)
    }

    def createDepotManifest(Map config) {
        def depotId = config.depotId
        def contentRoot = config.contentRoot
        def localPath = config.localPath ?: '*'
        def depotPath = config.depotPath ?: '.'
        def isRecursive = config.isRecursive != null ? config.isRecursive : true
        def exclude = config.exclude ?: '*.pdb'

        def depotManifest = steps.libraryResource("depot_build_template.vdf")
        depotManifest = depotManifest.replace("<DEPOTID>", depotId)
        depotManifest = depotManifest.replace("<CONTENTROOT>", contentRoot)
        depotManifest = depotManifest.replace("<LOCALPATH>", localPath)
        depotManifest = depotManifest.replace("<DEPOTPATH>", depotPath)
        depotManifest = depotManifest.replace("<ISRECURSIVE>", "${isRecursive ? '1' : '0'}")
        depotManifest = depotManifest.replace("<EXCLUDE>", exclude)

        steps.writeFile(file: "depot_build_${depotId}.vdf", text: depotManifest)
        return "depot_build_${depotId}.vdf"
    }

    def createAppManifest(Map config) {
        def appId = config.appId
        def depotId = config.depotId
        def contentRoot = config.contentRoot
        def description = config.description ?: ''
        def isPreview = config.isPreview ?: false
        def localContentPath = config.localContentPath ?: ''
        def branch = config.branch ?: ''
        def outputDir = config.outputDir ?: 'output'

        def appManifest = steps.libraryResource("app_build_template.vdf")
        appManifest = appManifest.replace("<APPID>", appId)
        appManifest = appManifest.replace("<DESCRIPTION>", description)
        appManifest = appManifest.replace("<ISPREVIEW>", "${isPreview ? '1' : '0'}")
        appManifest = appManifest.replace("<LOCALCONTENT>", localContentPath)
        appManifest = appManifest.replace("<BRANCH>", branch)
        appManifest = appManifest.replace("<OUTPUTDIR>", outputDir)
        appManifest = appManifest.replace("<CONTENTROOT>", contentRoot)
        appManifest = appManifest.replace("<DEPOTID>", depotId)

        steps.writeFile(file: "app_build_${appId}.vdf", text: appManifest)
        return "app_build_${appId}.vdf"
    }

    def tryDeploy(String credential, String steamCmdPath, String appManifest) {
        try {
            steps.log("Trying to deploy to Steam without SteamGuard...")
            executeDeploy(credential, steamCmdPath, appManifest)
        } catch (err) {
            // An aborted build must stop here, not ask for a Steam Guard code
            if (Errors.isAbort(err)) {
                throw err
            }
            steps.log.error("Steam deploy failed. Insert Steam Guard Code...")

            def guardCode = null
            steps.timeout(time: 3, unit: 'MINUTES') {
                guardCode = steps.input message: 'Insert Steam Guard code', ok: 'Submit',
                                  parameters: [
                                      steps.string(name: 'Steam Guard Code', defaultValue: '',
                                             description: 'Provide the pipeline with the required Steam Guard code.')
                                  ]
            }

            if (guardCode) {
                executeDeploy(credential, steamCmdPath, appManifest, guardCode)
            } else {
                steps.log.error("Failed to provide Steam Guard code.")
                steps.error("Steam Guard authentication failed")
            }
        }
    }

    private def executeDeploy(String credential, String steamCmdPath, String appManifest, String steamGuard = null) {
        steps.withCredentials([steps.usernamePassword(credentialsId: credential, passwordVariable: 'STEAMPASS', usernameVariable: 'STEAMUSER')]) {
            if (steamGuard) {
                steps.log("Deploying to Steam with SteamGuard code")
                steps.bat(label: "Deploy to Steam with SteamGuard",
                    script: "\"${steamCmdPath}\" +login %STEAMUSER% %STEAMPASS% \"${steamGuard}\" +run_app_build_http \"${appManifest}\" +quit")
            } else {
                steps.log("Deploying to Steam without SteamGuard")
                steps.bat(label: "Deploy to Steam without SteamGuard",
                    script: "\"${steamCmdPath}\" +login %STEAMUSER% +run_app_build_http \"${appManifest}\" +quit")
            }
        }
    }
}
