package com.buas.symbols

import com.buas.Params

/**
 * Sentry debug symbol upload.
 * Gracefully handles failures since Sentry being offline is a known non-fatal condition.
 */
class Sentry implements Serializable {
    def steps

    Sentry(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('SENTRY_CLI_PATH', '', 'Path to sentry-cli.exe'),
            p.str('SENTRY_AUTH_TOKEN_ID', '', 'Jenkins credential ID for Sentry auth token'),
            p.str('SENTRY_ORG', '', 'Sentry organization slug'),
            p.str('SENTRY_PROJECT', '', 'Sentry project slug')
        ]
    }

    def execute(Map params, Map ctx) {
        steps.withCredentials([steps.string(credentialsId: params.SENTRY_AUTH_TOKEN_ID, variable: 'SENTRY_TOKEN')]) {
            upload(
                cliPath:   params.SENTRY_CLI_PATH,
                authToken: steps.env.SENTRY_TOKEN,
                org:       params.SENTRY_ORG,
                project:   params.SENTRY_PROJECT,
                outputDir: ctx.outputDir
            )
        }
    }

    def upload(Map config) {
        def cliPath = config.cliPath
        def authToken = config.authToken
        def org = config.org
        def project = config.project
        def outputDir = config.outputDir

        try {
            steps.bat(label: "Upload debug symbols to Sentry",
                script: "\"${cliPath}\" --auth-token ${authToken} upload-dif -o ${org} -p ${project} ${outputDir}")
        } catch (err) {
            steps.log.error("Sentry upload failed: ${err}. This could be due to Sentry being offline.")
        }
    }
}
