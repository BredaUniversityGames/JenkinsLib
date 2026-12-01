package com.buas

/**
 * Pipeline-wide settings, set by stages(...) { }:
 *
 *   stages(agent: 'Windows', workspaceRoot: 'D:\\Jenkins') {
 *       ...
 *   }
 *
 * Every setting has a default, so stages { } without settings behaves as before.
 *
 * Static, like ModuleRegistry: each build loads the library's classes on its
 * own, so builds don't share these values.
 */
class Settings {
    static final Map DEFAULTS = [
        // Label of the agents that run the pipeline
        agent:         'Windows',
        // Folder on the agent that holds one workspace per job
        workspaceRoot: 'C:\\Jenkins',
    ]

    private static Map current = [:] + DEFAULTS

    /** Replaces the settings with the defaults plus `settings`. Fails the build on unknown names. */
    static void apply(steps, Map settings) {
        def given = settings ?: [:]
        def unknown = given.keySet().findAll { !DEFAULTS.containsKey(it) }
        if (unknown) {
            steps.error("Unknown stages() setting(s): ${unknown.join(', ')}. " +
                        "Known settings: ${DEFAULTS.keySet().join(', ')}")
        }
        current = [:] + DEFAULTS + given
    }

    static String getAgent() {
        return current.agent
    }

    /** The job's workspace on the agent, e.g. C:\Jenkins\Team/Game. */
    static String workspace(steps) {
        return "${current.workspaceRoot}\\${steps.env.JOB_NAME}"
    }
}
