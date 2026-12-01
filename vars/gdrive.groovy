/**
 * Google Drive deployment module.
 * Usage: gdrive.deploy()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.deploy.GDrive

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new GDrive(this)
    }
    return _impl
}

def deploy(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'deploy',
        name:     'GDrive Deploy',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
