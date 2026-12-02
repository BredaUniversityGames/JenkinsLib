package com.buas

/**
 * Helpers for exceptions caught in pipeline code.
 */
class Errors implements Serializable {

    /**
     * True when the build was aborted (the Abort button, a timeout, or an
     * input step that was rejected): Jenkins throws FlowInterruptedException.
     * Code that catches errors to retry or report should rethrow these.
     *
     * Checked by class name, so the library doesn't import Jenkins internals.
     */
    static boolean isAbort(Throwable err) {
        return err != null && err.getClass().getName() == 'org.jenkinsci.plugins.workflow.steps.FlowInterruptedException'
    }
}
