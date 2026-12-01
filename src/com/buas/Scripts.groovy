package com.buas

/**
 * Runs the PowerShell scripts in resources/powershell on the agent.
 *
 * Values go in as environment variables, never pasted into the script
 * text, so quotes or `$` in paths and secrets can't break or change the
 * script, and secrets don't show up in the script Jenkins writes to disk.
 *
 * Usage (inside node):
 *   Scripts.run(steps, 'zip.ps1', [ZIP_SOURCE: src, ZIP_DEST: dest], label: 'Zip')
 *   def out = Scripts.run(steps, 'ue5-list-engines.ps1', [:], returnStdout: true)
 */
class Scripts implements Serializable {

    static def run(Map options = [:], steps, String name, Map env) {
        def script = steps.libraryResource('powershell/' + name)
        def envList = []
        env.each { key, value -> envList << (key + '=' + (value == null ? '' : value)) }

        def args = [script: script, label: options.label ?: name]
        if (options.returnStdout) {
            args.returnStdout = true
        }
        def result = null
        steps.withEnv(envList) {
            result = steps.powershell(args)
        }
        return result
    }
}
