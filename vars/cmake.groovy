/**
 * CMake build module.
 * Usage: cmake.build(), cmake.test(), cmake.pack(), cmake.workflow()
 *
 * Automatically detects CMakePresets.json from the workspace (previous build)
 * and populates pipeline parameters with available presets. Falls back to
 * manual generator/config/platform parameters when no presets are found.
 *
 * Preset lists can also be provided explicitly via overrides:
 *   cmake.build(CMAKE_BUILD_PRESETS: ['debug-build', 'release-build'])
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.build.CMake

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new CMake(this)
    }
    return _impl
}

def build(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'build',
        name:     'CMake Build',
        params:   impl.buildPipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}

def test(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'test',
        name:     'CMake Test',
        params:   impl.testPipelineParams(overrides),
        execute:  { params, ctx -> impl.executeTest(params, ctx) }
    )
}

def pack(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'pack',
        name:     'CMake Package',
        params:   impl.packagePipelineParams(overrides),
        execute:  { params, ctx -> impl.executePack(params, ctx) }
    )
}

def workflow(Map overrides = [:]) {
    def impl = getImpl()
    def workflowParams = impl.workflowPipelineParams(overrides)
    if (!workflowParams) {
        log.warning("cmake.workflow() requires workflow presets in CMakePresets.json")
        return
    }
    ModuleRegistry.register(
        category: 'build',
        name:     'CMake Workflow',
        params:   workflowParams,
        execute:  { params, ctx -> impl.executeWorkflow(params, ctx) }
    )
}

// Direct-use methods
def configure(Map config) { getImpl().configure(config) }
def configureWithPreset(Map config) { getImpl().configureWithPreset(config) }
def buildProject(Map config) { getImpl().build(config) }
def buildWithPreset(Map config) { getImpl().buildWithPreset(config) }
def install(Map config) { getImpl().install(config) }
def testWithPreset(Map config) { getImpl().testWithPreset(config) }
def packageProject(Map config) { getImpl().pack(config) }
def packageWithPreset(Map config) { getImpl().packageWithPreset(config) }
def workflowWithPreset(Map config) { getImpl().workflowWithPreset(config) }
