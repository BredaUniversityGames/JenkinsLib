/**
 * Visual Studio / MSBuild module.
 * Usage: vs.build(), vs.test()
 *
 * Testing supports CTest and GoogleTest frameworks.
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.build.VS

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new VS(this)
    }
    return _impl
}

def build(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'build',
        name:     'VS Build',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}

def test(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'test',
        name:     'VS Test',
        params:   impl.testPipelineParams(overrides),
        execute:  { params, ctx -> impl.executeTest(params, ctx) }
    )
}
