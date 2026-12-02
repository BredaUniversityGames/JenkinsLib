/**
 * Pipeline Orchestrator - Composable pipeline for student game projects.
 *
 * Usage: In your project's Jenkinsfile, compose modules:
 *
 *   library identifier: 'JenkinsLib@main',
 *       retriever: modernSCM([$class: 'GitSCMSource',
 *           remote: 'https://github.com/BredaUniversityGames/JenkinsLib'])
 *
 *   stages {
 *       perforce.sync()
 *       ue5.build()
 *       // ue5.test()
 *       steam.deploy()
 *       discord.alert()
 *   }
 *
 * Matrix builds — repeat a set of stages for every axis combination:
 *
 *   stages {
 *       perforce.sync()
 *       matrix(UE5_BUILD_PLATFORM: ['Win64', 'PS4'],
 *              UE5_BUILD_CONFIG: ['Development', 'Shipping']) {
 *           ue5.build()
 *           steam.deploy()
 *       }
 *       discord.alert()
 *   }
 *
 * Comment/uncomment modules to add/remove both their stages AND parameters.
 * Each module can accept overrides for default parameter values:
 *
 *   stages {
 *       perforce.sync(P4_HOST: 'ssl:custom.host:1666')
 *       ue5.build(UE5_BUILD_CONFIG: 'Shipping')
 *       steam.deploy()
 *       discord.alert()
 *   }
 *
 * Settings for the whole pipeline go in front of the body; each has a default:
 *
 *   stages(agent: 'Windows', workspaceRoot: 'C:\\Jenkins') {
 *       ...
 *   }
 *
 *   agent          label of the agents that run the pipeline (default 'Windows')
 *   workspaceRoot  folder on the agent with one workspace per job (default 'C:\\Jenkins')
 */

import com.buas.Errors
import com.buas.ModuleRegistry
import com.buas.Params
import com.buas.Settings

def call(Closure body) {
    call([:], body)
}

def call(Map settings, Closure body) {
    Settings.apply(this, settings)

    def modules
    ModuleRegistry.begin()
    try {
        body()
    } finally {
        modules = ModuleRegistry.drain()
    }

    // Validate at most one matrix block
    def matrixCount = modules.count { it.category == 'matrix' }
    if (matrixCount > 1) {
        error("Only one matrix block is supported per pipeline. Found ${matrixCount}.")
    }

    // Collect parameters from all registered modules
    def allParams = []
    modules.each { mod ->
        allParams.addAll(mod.params ?: [])
    }
    allParams << Params.param('booleanParam', [name: 'REFRESH_PARAMETERS',
                     defaultValue: false,
                     description: 'Only refresh pipeline parameters (skip build)'])
    allParams << Params.param('booleanParam', [name: 'CLEAN_WORKSPACE',
                     defaultValue: params?.CLEAN_WORKSPACE != null ? params.CLEAN_WORKSPACE : true,
                     description: 'Clean workspace after build'])
    properties([parameters(Params.toJenkins(this, allParams))])

    if (params.REFRESH_PARAMETERS) {
        if (params.CLEAN_WORKSPACE) {
            node(Settings.agent) {
                ws(Settings.workspace(this)) {
                    cleanWs()
                }
            }
        }
        currentBuild.result = 'NOT_BUILT'
        echo "Parameters refreshed. Rebuild with 'Build with Parameters' to run the pipeline."
        return
    }

    // Split modules into pre-matrix, matrix, post-matrix by registration order
    def matrixIndex = modules.findIndexOf { it.category == 'matrix' }
    def preMatrixModules, matrixModule, postMatrixModules

    if (matrixIndex >= 0) {
        preMatrixModules  = matrixIndex > 0 ? modules[0..<matrixIndex] : []
        matrixModule      = modules[matrixIndex]
        postMatrixModules = matrixIndex < modules.size() - 1 ? modules[(matrixIndex + 1)..<modules.size()] : []
    } else {
        preMatrixModules  = modules
        matrixModule      = null
        postMatrixModules = []
    }

    // Flatten all modules (including matrix inner modules) for finally-block
    def allModulesFlat = modules.collectMany { mod ->
        mod.category == 'matrix' ? (mod.modules ?: []) : [mod]
    }

    // Category execution order
    def categoryOrder = ['vcs', 'build', 'test', 'review', 'pack', 'deploy', 'symbols']

    node(Settings.agent) {
        ws(Settings.workspace(this)) {
            def ctx = [outputDir: "${env.WORKSPACE}\\Output"]

            try {
                // Phase 1: Pre-matrix modules
                executeModulesByCategory(preMatrixModules, categoryOrder, params, ctx)

                // Phase 2: Matrix (if present)
                if (matrixModule) {
                    executeMatrix(matrixModule, categoryOrder, ctx)
                }

                // Phase 3: Post-matrix modules
                executeModulesByCategory(postMatrixModules, categoryOrder, params, ctx)

                currentBuild.result = currentBuild.result ?: 'SUCCESS'
            } catch (err) {
                // Jenkins only marks an aborted build ABORTED after the
                // pipeline ends; set it now so alerts report it correctly
                currentBuild.result = Errors.isAbort(err) ? 'ABORTED' : (currentBuild.result ?: 'FAILURE')
                throw err
            } finally {
                def status = currentBuild.result ?: 'SUCCESS'

                // Run alert modules (from all modules, including matrix inner modules)
                allModulesFlat.findAll { it.category == 'alert' }.each { mod ->
                    stage(mod.name) {
                        try {
                            mod.alert(status, params, ctx)
                        } catch (alertErr) {
                            log.warning("Alert failed: ${alertErr}")
                        }
                    }
                }

                // Run module cleanup (from all modules, including matrix inner modules)
                allModulesFlat.findAll { it.hasCleanup == true }.each { mod ->
                    try {
                        mod.cleanup(params, ctx)
                    } catch (cleanupErr) {
                        log.warning("Cleanup failed for ${mod.name}: ${cleanupErr}")
                    }
                }

                if (params.CLEAN_WORKSPACE) {
                    cleanWs()
                }
            }
        }
    }
}

/**
 * Execute modules grouped by category, in category order.
 * Deploy modules run in parallel; all others run sequentially.
 */
private void executeModulesByCategory(List modules, List categoryOrder, effectiveParams, Map ctx) {
    for (category in categoryOrder) {
        def mods = modules.findAll { it.category == category && matchesCondition(it, effectiveParams) }
        if (!mods) continue

        if (category == 'deploy') {
            stage('Deploy') {
                def branches = [:]
                for (mod in mods) {
                    def m = mod
                    branches[m.name] = {
                        stage(m.name) {
                            catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                                m.execute(effectiveParams, ctx)
                            }
                        }
                    }
                }
                parallel branches
            }
        } else {
            for (mod in mods) {
                stage(mod.name) {
                    mod.execute(effectiveParams, ctx)
                }
            }
        }
    }
}

/**
 * Check whether a module's 'when' condition (if any) matches the current params.
 * Condition values are lists — the param value must be contained in the list.
 */
private boolean matchesCondition(Map mod, effectiveParams) {
    def condition = mod.when
    if (!condition) return true
    return condition.every { key, allowedValues ->
        def actual = effectiveParams[key]
        return actual != null && allowedValues.contains(actual)
    }
}

/**
 * Execute the matrix: iterate over each axis combination sequentially,
 * running inner modules by category for each combination.
 */
private void executeMatrix(Map matrixModule, List categoryOrder, Map ctx) {
    def combinations = matrixModule.combinations
    def innerModules = matrixModule.modules
    def results = []

    stage('Matrix') {
        for (int i = 0; i < combinations.size(); i++) {
            def combo = combinations[i]
            def comboLabel = combo.collect { k, v -> "${v}" }.join(' / ')

            stage(comboLabel) {
                // Merge axis values into params so modules read the correct values
                // (map literal + putAll: the sandbox blocks `new LinkedHashMap(map)`)
                def effectiveParams = [:]
                effectiveParams.putAll(params)
                effectiveParams.putAll(combo)

                // Clone context with a per-combination output directory
                def comboCtx = [:]
                comboCtx.putAll(ctx)
                def subDir = combo.values().collect { "${it}" }.join('\\')
                comboCtx.outputDir = "${ctx.outputDir}\\${subDir}"

                try {
                    executeModulesByCategory(innerModules, categoryOrder, effectiveParams, comboCtx)
                } finally {
                    // Kept even when a combination fails, for the alerts
                    results << comboCtx
                    mergeMatrixResults(ctx, results)
                }
            }
        }
    }
}

/**
 * Copies what the matrix combinations found back into the shared ctx, so
 * alerts and modules after the matrix see it (each combination works on a
 * copy). Build config and platform list every distinct value
 * ("Debug, Release"); other values come from the last combination that set
 * them. ctx.matrixResults keeps each combination's own ctx.
 */
@NonCPS
private static void mergeMatrixResults(Map ctx, List results) {
    def joined = ['buildConfig', 'buildPlatform']
    def keys = []
    results.each { r -> r.keySet().each { k -> if (!keys.contains(k)) keys << k } }
    keys.removeAll(['outputDir', 'matrixResults'])

    keys.each { key ->
        def values = results.findAll { it[key] != null }.collect { it[key] }
        if (!values) {
            return
        }
        if (joined.contains(key)) {
            ctx[key] = values.collect { it.toString() }.unique().join(', ')
        } else {
            ctx[key] = values.last()
        }
    }
    ctx.matrixResults = results.collect { r ->
        def copy = [:]
        copy.putAll(r)
        copy.remove('matrixResults')
        copy
    }
}
