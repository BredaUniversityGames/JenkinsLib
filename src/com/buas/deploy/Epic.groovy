package com.buas.deploy

import com.buas.Params

/**
 * Epic Games Store deployment via BuildPatchTool.
 */
class Epic implements Serializable {
    def steps

    Epic(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('EPIC_BPT_PATH', '', 'Path to BuildPatchTool.exe'),
            p.str('EPIC_ORG_ID', '', 'Epic organization ID'),
            p.str('EPIC_PRODUCT_ID', '', 'Epic product ID'),
            p.str('EPIC_ARTIFACT_ID', '', 'Epic artifact ID'),
            p.str('EPIC_CLIENT_ID', '', 'Epic client ID'),
            p.str('EPIC_CLIENT_SECRET_ID', '', 'Jenkins credential ID for Epic client secret')
        ]
    }

    def execute(Map params, Map ctx) {
        deploy(
            bptPath:        params.EPIC_BPT_PATH,
            orgId:          params.EPIC_ORG_ID,
            productId:      params.EPIC_PRODUCT_ID,
            artifactId:     params.EPIC_ARTIFACT_ID,
            clientId:       params.EPIC_CLIENT_ID,
            clientSecretId: params.EPIC_CLIENT_SECRET_ID,
            contentDir:     ctx.outputDir,
            platform:       ctx.buildPlatform ?: 'Win64'
        )
    }

    def deploy(Map config) {
        def bptPath = config.bptPath
        def orgId = config.orgId
        def productId = config.productId
        def artifactId = config.artifactId
        def clientId = config.clientId
        def clientSecretId = config.clientSecretId
        def contentDir = config.contentDir
        def platform = config.platform ?: 'Win64'
        def buildVersion = config.buildVersion ?: "${steps.env.JOB_BASE_NAME}-${steps.env.BUILD_NUMBER}"

        def platformDir = steps.utilWin.platformOutputDir(platform)
        def buildRoot = "${contentDir}\\${platformDir}"

        steps.withCredentials([steps.string(credentialsId: clientSecretId, variable: 'EPIC_SECRET')]) {
            steps.bat(label: "Deploy to Epic Games Store",
                script: "\"${bptPath}\" " +
                        "-mode=UploadBinary " +
                        "-OrganizationId=\"${orgId}\" " +
                        "-ProductId=\"${productId}\" " +
                        "-ArtifactId=\"${artifactId}\" " +
                        "-ClientId=\"${clientId}\" " +
                        "-ClientSecret=%EPIC_SECRET% " +
                        "-BuildRoot=\"${buildRoot}\" " +
                        "-BuildVersion=\"${buildVersion}\" " +
                        "-Platform=${platform}")
        }
    }
}
