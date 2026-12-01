/**
 * Console messages.
 * Usage: log('message'), log.warning('message'), log.error('message')
 *
 * log.error() only prints; use error() to fail the build.
 */

def call(message) {
    echo "${message}"
}

def warning(message) {
    echo "WARNING: ${message}"
}

def error(message) {
    echo "ERROR: ${message}"
}
