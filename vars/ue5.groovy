/**
 * Unreal Engine 5 module.
 * Usage: ue5.build(), ue5.test()
 *
 * Direct-use methods: ue5.runTests(), ue5.getTestResults(), ue5.getJUnitXMLFromJSON(), ue5.fixupRedirects()
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.build.UE5

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new UE5(this)
    }
    return _impl
}

def build(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'build',
        name:     'UE5 Build',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}

def test(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'test',
        name:     'UE5 Test',
        params:   impl.testPipelineParams(overrides),
        execute:  { params, ctx -> impl.executeTest(params, ctx) }
    )
}

// Direct-use methods
def runTests(Map config) { getImpl().runTests(config) }
def getTestResults() { return getImpl().getTestResults() }
def getJUnitXMLFromJSON(String jsonContent) { return getImpl().getJUnitXMLFromJSON(jsonContent) }
def fixupRedirects(Map config) { getImpl().fixupRedirects(config) }
