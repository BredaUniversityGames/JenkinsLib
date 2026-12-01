package com.buas.deploy

import com.buas.Params
import com.buas.Scripts
import com.buas.build.Zip

/**
 * Google Drive deployment.
 * Uploads build artifacts to Google Drive using the Drive v3 resumable upload API.
 * Signing, the token request and the upload run on the agent in
 * resources/powershell/gdrive-upload.ps1, so the service-account key and
 * the access token never reach the controller.
 */
class GDrive implements Serializable {
    def steps

    GDrive(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.cred('GDRIVE_CREDENTIALS_ID', 'org.jenkinsci.plugins.plaincredentials.impl.FileCredentialsImpl',
                'GDrive service account file', true),
            p.str('GDRIVE_FOLDER_ID', '', 'Google Drive parent folder ID')
        ]
    }

    def execute(Map params, Map ctx) {
        deploy(
            credentialsId:   params.GDRIVE_CREDENTIALS_ID,
            source:          ctx.outputDir,
            folderId:        params.GDRIVE_FOLDER_ID,
            platform:        ctx.buildPlatform ?: 'Win64',
            config:          ctx.buildConfig ?: 'Development'
        )
    }

    def deploy(Map config) {
        def credentialsId = config.credentialsId
        def source = config.source
        def folderId = config.folderId
        def platform = config.platform ?: 'Win64'
        def buildConfig = config.config ?: 'Development'

        if (!credentialsId) { steps.error("GDRIVE_CREDENTIALS_ID is required") }
        if (!folderId)      { steps.error("GDRIVE_FOLDER_ID is required") }

        def platformDir = steps.utilWin.platformOutputDir(platform)
        def buildNum = steps.env.BUILD_NUMBER.toString().padLeft(3, '0')
        def archiveName = "${steps.env.JOB_BASE_NAME}_${platform}_${buildConfig}_${buildNum}"
        def sourceDir = "${source}\\${platformDir}"

        new Zip(steps).execute(
            [ZIP_SOURCE_DIR: sourceDir, ZIP_ARCHIVE_NAME: archiveName],
            [:]
        )

        def zipPath = "${steps.env.WORKSPACE}\\${archiveName}.zip"

        steps.withCredentials([steps.file(credentialsId: credentialsId, variable: 'GDRIVE_SECRET')]) {
            Scripts.run(steps, 'gdrive-upload.ps1',
                [GDRIVE_FILE: zipPath, GDRIVE_FILE_NAME: "${archiveName}.zip", GDRIVE_FOLDER_ID: folderId],
                label: "Upload ${archiveName}.zip to Google Drive")
        }

        steps.bat(script: "del /f \"${zipPath}\"")
    }
}
