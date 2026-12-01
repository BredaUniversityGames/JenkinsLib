package com.buas

/**
 * Central registry for pipeline modules.
 *
 * stages { } calls begin(), runs its body, in which modules register
 * themselves via register(), then calls drain() to take the registered
 * modules in order.
 *
 * matrix { } and only { } capture the modules their body registers with
 * push() and pop(). The registry is a stack of lists: push() starts a new
 * list, pop() removes the top one and returns it, register() adds to the top.
 *
 * Uses static fields to avoid CPS serialization issues: @Field variables
 * on vars/ scripts are serialized with each continuation, so changes made
 * inside closures are lost when the continuation resumes. Each build loads
 * the library's classes on its own, so builds don't share this state.
 */
class ModuleRegistry {
    private static List stack = [[]]
    private static boolean collecting = false

    /**
     * Registers a module. Keys:
     *   category  vcs, build, test, review, pack, deploy, symbols, alert or matrix
     *   name      stage name
     *   params    parameters the module declares
     *   execute   { params, ctx -> } runs the stage
     *   alert     { status, params, ctx -> } for category 'alert', runs after the build
     *   cleanup   { params, ctx -> } optional, runs after the build
     * hasCleanup is set from cleanup unless given.
     */
    static void register(Map config) {
        def module = [:] + config
        if (module.hasCleanup == null) {
            module.hasCleanup = module.cleanup != null
        }
        top().add(module)
    }

    /** Starts collecting modules for stages { }, dropping anything left over. */
    static void begin() {
        stack = [[]]
        collecting = true
    }

    /** Stops collecting and returns the registered modules in order, leaving the registry empty. */
    static List drain() {
        def result = stack.get(0)
        stack = [[]]
        collecting = false
        return result
    }

    /** True while stages { } runs its body, so a module call there registers instead of running. */
    static boolean isCollecting() {
        return collecting
    }

    /** Starts capturing modules for a nested block (matrix, only). */
    static void push() {
        stack.add([])
    }

    /** Returns the modules registered since the matching push(), or [] without one. */
    static List pop() {
        if (stack.size() < 2) {
            return []
        }
        return stack.remove(stack.size() - 1)
    }

    private static List top() {
        return stack.get(stack.size() - 1)
    }
}
