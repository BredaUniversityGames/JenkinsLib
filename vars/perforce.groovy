/**
 * Perforce/Helix Core module.
 * Usage: perforce.sync()
 *
 * Direct-use methods: perforce.createTicket(), perforce.getLatestChangelist(), etc.
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.vcs.Perforce

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Perforce(this)
    }
    return _impl
}

def sync(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'vcs',
        name:     'P4 Sync',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) },
        cleanup:  { params, ctx -> impl.executeCleanup(params, ctx) }
    )
}

// Direct-use methods
def createTicket(Map config) { return getImpl().createTicket(config) }
def getLatestChangelist(Map config) { return getImpl().getLatestChangelist(config) }
def unshelve(Map config) { getImpl().unshelve(config) }
def getChangelistDescription(Map config) { return getImpl().getChangelistDescription(config) }
def publish(Map config) { getImpl().publish(config) }
