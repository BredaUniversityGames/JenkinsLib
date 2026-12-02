package org.jenkinsci.plugins.workflow.steps

/**
 * Test stand-in for Jenkins' FlowInterruptedException (thrown when a build
 * is aborted), which isn't on the test classpath. Only the name matters:
 * com.buas.Errors.isAbort() checks the class name.
 */
class FlowInterruptedException extends InterruptedException {
    FlowInterruptedException() { super('aborted') }
}
