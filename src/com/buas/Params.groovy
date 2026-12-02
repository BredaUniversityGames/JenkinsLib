package com.buas

/**
 * Builds the pipeline parameters a module declares.
 *
 * A parameter's default is, in order:
 *   1. the override passed to the module, e.g. perforce.sync(P4_HOST: 'ssl:host:1666')
 *   2. the value the previous build used
 *   3. the module's own default
 *
 * Only a missing (null) value falls through to the next one, so an override
 * or previous value of false or '' is kept.
 *
 * A choice parameter takes its list from an override named <NAME>_CHOICES
 * (e.g. UE5_BUILD_PLATFORM_CHOICES: ['Win64', 'Linux']). Its default (the
 * first choice for Jenkins) follows the same order: a plain override
 * (UE5_BUILD_CONFIG: 'Shipping'), else the previous build's value.
 *
 * Each method returns a plain map; stages() turns the collected maps into
 * Jenkins parameters with Params.toJenkins().
 *
 * Usage, in a module's pipelineParams(overrides):
 *   def p = new Params(steps, overrides)
 *   return [
 *       p.str('P4_HOST', 'ssl:perforce.example.com:1666', 'Perforce server host'),
 *       p.choice('UE5_BUILD_CONFIG', ['Development', 'Shipping'], 'Build configuration'),
 *   ]
 */
class Params implements Serializable {
    private final def steps
    private final Map overrides
    private final Map previous

    Params(steps, Map overrides) {
        this.steps = steps
        this.overrides = overrides ?: [:]
        this.previous = steps.params ?: [:]
    }

    /** The override, else the previous build's value, else the fallback. */
    def value(String name, fallback = null) {
        if (overrides[name] != null) {
            return overrides[name]
        }
        if (previous[name] != null) {
            return previous[name]
        }
        return fallback
    }

    Map str(String name, String fallback, String description) {
        return param('string', [name: name, defaultValue: value(name, fallback), description: description])
    }

    Map bool(String name, boolean fallback, String description) {
        return param('booleanParam', [name: name, defaultValue: value(name, fallback), description: description])
    }

    /**
     * A choice parameter. The first choice is Jenkins' default, so the
     * override (or else the previous build's value) is moved to the top.
     * An override that isn't one of the choices fails the build.
     */
    Map choice(String name, List choices, String description) {
        def list = overrides[name + '_CHOICES'] ?: choices
        def preferred = previous[name]
        if (overrides[name] != null) {
            preferred = overrides[name]
            if (!list.contains(preferred)) {
                steps.error("${name}: '${preferred}' is not one of the choices: ${list.join(', ')}")
            }
        }
        return param('choice', [name: name, choices: reorderChoices(list, preferred), description: description])
    }

    /**
     * A credentials parameter. `required` is only passed to Jenkins when given,
     * so the parameter keeps Jenkins' own default otherwise.
     */
    Map cred(String name, String credentialType, String description, Boolean required = null) {
        def args = [name: name, defaultValue: value(name, ''), credentialType: credentialType, description: description]
        if (required != null) {
            args.required = required
        }
        return param('credentials', args)
    }

    /**
     * A parameter as a plain map: [symbol: 'string', arguments: [name: ..., ...]].
     * `symbol` is the Jenkins step that builds it (string, booleanParam,
     * choice, credentials). Modules and matrix can read the name without
     * touching Jenkins objects, which the Groovy sandbox doesn't allow.
     */
    static Map param(String symbol, Map arguments) {
        return [symbol: symbol, arguments: arguments]
    }

    /** Drops parameters whose name already appeared earlier in the list. */
    @NonCPS
    static List unique(List params) {
        def seen = [] as Set
        return params.findAll { seen.add(it.arguments.name) }
    }

    /**
     * Turns parameter maps into Jenkins parameter definitions for
     * properties([parameters(...)]). Duplicate names keep the first one.
     */
    static List toJenkins(steps, List params) {
        def result = []
        for (p in unique(params)) {
            switch (p.symbol) {
                case 'string':       result << steps.string(p.arguments); break
                case 'booleanParam': result << steps.booleanParam(p.arguments); break
                case 'choice':       result << steps.choice(p.arguments); break
                case 'credentials':  result << steps.credentials(p.arguments); break
                default: steps.error("Unknown parameter type '${p.symbol}' for ${p.arguments.name}")
            }
        }
        return result
    }

    /** Moves `previous` to the top of `choices`, if it's one of them. */
    @NonCPS
    static List reorderChoices(List choices, previous) {
        if (previous == null || !choices.contains(previous)) {
            return choices
        }
        return [previous] + choices.findAll { it != previous }
    }
}
