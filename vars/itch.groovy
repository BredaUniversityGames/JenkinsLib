/**
 * itch.io deployment module.
 * Usage: itch.deploy()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.deploy.Itch

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Itch(this)
    }
    return _impl
}

def deploy(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'deploy',
        name:     'itch.io Deploy',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
