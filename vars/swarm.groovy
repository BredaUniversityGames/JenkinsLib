/**
 * Helix Swarm code review module.
 * Usage: swarm.review()
 *
 * Direct-use methods: swarm.createReview(), swarm.upVote(), swarm.comment(), etc.
 */

import groovy.transform.Field
import com.buas.ModuleRegistry
import com.buas.review.Swarm

@Field def _impl = null

private def getImpl() {
    if (_impl == null) {
        _impl = new Swarm(this)
    }
    return _impl
}

def review(Map overrides = [:]) {
    def impl = getImpl()
    ModuleRegistry.register(
        category: 'review',
        name:     'Swarm Review',
        params:   impl.pipelineParams(overrides),
        execute:  { params, ctx -> impl.execute(params, ctx) }
    )
}

// Direct-use methods
def createReview(Map config) { return getImpl().createReview(config) }
def getReviewID(String curlResponse) { return getImpl().getReviewID(curlResponse) }
def getReviewAuthor(String curlResponse) { return getImpl().getReviewAuthor(curlResponse) }
def upVote(Map config) { getImpl().upVote(config) }
def downVote(Map config) { getImpl().downVote(config) }
def comment(Map config) { getImpl().comment(config) }
def setState(Map config) { getImpl().setState(config) }
def needsReview(Map config) { getImpl().needsReview(config) }
def needsRevision(Map config) { getImpl().needsRevision(config) }
def approve(Map config) { getImpl().approve(config) }
def archive(Map config) { getImpl().archive(config) }
def reject(Map config) { getImpl().reject(config) }
def getParticipantsOfGroup(String groupName, String groups) { return getImpl().getParticipantsOfGroup(groupName, groups) }
def getParticipantsOfGroups(List groupNames, String groups) { return getImpl().getParticipantsOfGroups(groupNames, groups) }
