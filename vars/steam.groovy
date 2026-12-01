/**
 * Steam deployment module.
 * Usage: steam.deploy()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.deploy.Steam

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Steam(this)
    }
    return _impl
}

def deploy(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'deploy',
        name:     'Steam Deploy',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
