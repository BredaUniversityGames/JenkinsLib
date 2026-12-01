/**
 * Sentry debug symbols module.
 * Usage: sentry.upload()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.symbols.Sentry

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Sentry(this)
    }
    return _impl
}

def upload(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'symbols',
        name:     'Debug Symbols',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
