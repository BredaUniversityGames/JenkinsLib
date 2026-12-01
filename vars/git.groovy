/**
 * Git module.
 * Usage: git.sync()
 *
 * Direct-use methods: git.getCommitHash(), git.getCommitMessage()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.vcs.Git

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Git(this)
    }
    return _impl
}

def sync(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'vcs',
        name:     'Git Sync',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}

// Direct-use methods
def getCommitHash() { return getImpl().getCommitHash() }
def getCommitMessage() { return getImpl().getCommitMessage() }
