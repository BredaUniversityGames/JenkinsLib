/**
 * Zip packaging module.
 * Usage: zip.pack()
 *
 * Creates a ZIP archive from a source directory. Works with any build
 * system — no CPack or install() rules required.
 *
 * Example (inside a matrix with CMake presets):
 *
 *   stages {
 *       git.sync()
 *       matrix(CMAKE_BUILD_PRESET: ['Developer-Packaging', 'Release-Game']) {
 *           cmake.build()
 *           zip.pack(ZIP_SOURCE_DIR: 'build/${CMAKE_BUILD_PRESET}/bin/game')
 *       }
 *       github.release()
 *   }
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.build.Zip

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Zip(this)
    }
    return _impl
}

def pack(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'pack',
        name:     'Zip Package',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}
