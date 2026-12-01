/**
 * Epic Games Store deployment module.
 * Usage: epic.deploy()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.deploy.Epic

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Epic(this)
    }
    return _impl
}

def deploy(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'deploy',
        name:     'EGS Deploy',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
