package com.buas.review

import com.buas.Params
import com.buas.vcs.Perforce
import groovy.json.JsonSlurper

/**
 * Helix Swarm code review integration via REST API (v9).
 */
class Swarm implements Serializable {
    def steps

    Swarm(steps) {
        this.steps = steps
    }

    def pipelineParams(Map overrides = [:]) {
        def p = new Params(steps, overrides)
        return [
            p.str('SWARM_URL', '', 'Swarm server URL'),
            p.str('SWARM_USER', '', 'Swarm user ID')
        ]
    }

    def execute(Map params, Map ctx) {
        def ticket = new Perforce(steps).createTicket(
            credential: params.P4_CREDENTIAL,
            host: params.P4_HOST
        )

        def response = createReview(
            user: params.SWARM_USER,
            ticket: ticket,
            swarmUrl: params.SWARM_URL,
            changelistId: ctx.changelist ?: steps.env.P4_CHANGELIST
        )

        ctx.reviewId = getReviewID(response)
        ctx.reviewAuthor = getReviewAuthor(response)
        ctx.swarmUrl = params.SWARM_URL
    }

    /**
     * Creates a review for a changelist. Returns Swarm's JSON response, for
     * getReviewID() and getReviewAuthor().
     */
    def createReview(Map config) {
        def data = [['change', config.changelistId]]
        (config.participants ?: []).each { data << ['reviewers[]', it] }

        return api(config, 'POST', "${config.swarmUrl}/api/v9/reviews/", data,
            'Create Swarm review', true)
    }

    def getReviewID(String curlResponse) {
        return parseJson(curlResponse).review?.id
    }

    def getReviewAuthor(String curlResponse) {
        return parseJson(curlResponse).review?.author
    }

    def upVote(Map config) {
        api(config, 'POST', "${config.swarmUrl}/reviews/${config.reviewId}/vote/up", [], 'Upvote Swarm review')
    }

    def downVote(Map config) {
        api(config, 'POST', "${config.swarmUrl}/reviews/${config.reviewId}/vote/down", [], 'Downvote Swarm review')
    }

    def comment(Map config) {
        api(config, 'POST', "${config.swarmUrl}/api/v9/comments/",
            [['topic', "reviews/${config.reviewId}"], ['body', config.comment]], 'Comment on Swarm review')
    }

    def setState(Map config) {
        api(config, 'PATCH', "${config.swarmUrl}/api/v9/reviews/${config.reviewId}/state/",
            [['state', config.state]], "Set Swarm review state to ${config.state}")
    }

    /**
     * Calls the Swarm API with curl.
     *
     * - user:ticket goes in through an environment variable, so the ticket
     *   doesn't show up in the console log.
     * - Each form value is written to a file and sent with
     *   --data-urlencode name@file: quotes, % or & in a comment can't break
     *   the command, and the value is URL-encoded.
     * - -f makes an HTTP error fail the step instead of passing silently.
     */
    private def api(Map config, String method, String url, List data, String label, boolean returnStdout = false) {
        def tmp = steps.pwd(tmp: true)
        def args = []
        for (int i = 0; i < data.size(); i++) {
            def file = "${tmp}\\swarm-data-${i}.txt"
            steps.writeFile(file: file, text: (data[i][1] == null ? '' : data[i][1].toString()))
            args << "--data-urlencode \"${data[i][0]}@${file}\""
        }
        def script = "@curl -s -S -f -u \"%SWARM_AUTH%\" -X ${method} ${args.join(' ')} \"${url}\""

        def result = null
        steps.withEnv(["SWARM_AUTH=${config.user}:${config.ticket}"]) {
            result = returnStdout ? steps.bat(label: label, script: script, returnStdout: true)
                                  : steps.bat(label: label, script: script)
        }
        return result
    }

    /** Parses a JSON response, skipping anything before the first '{'. */
    @NonCPS
    private static Map parseJson(String response) {
        def text = response ?: ''
        def start = text.indexOf('{')
        if (start < 0) {
            return [:]
        }
        def parsed = new JsonSlurper().parseText(text.substring(start))
        // Plain maps only, so nothing unserializable outlives this method
        return [review: parsed.review == null ? null : [id: parsed.review.id, author: parsed.review.author]]
    }

    def needsReview(Map config) {
        config.state = "needsReview"
        setState(config)
    }

    def needsRevision(Map config) {
        config.state = "needsRevision"
        setState(config)
    }

    def approve(Map config) {
        config.state = "approved"
        setState(config)
    }

    def archive(Map config) {
        config.state = "archived"
        setState(config)
    }

    def reject(Map config) {
        config.state = "rejected"
        setState(config)
    }

    def getParticipantsOfGroup(String groupName, String groups) {
        def participants = []
        def groupsParsed = new JsonSlurper().parseText(groups)

        groupsParsed.groups.each { group ->
            if (group.name == groupName) {
                participants = group.swarmID
            }
        }

        return participants
    }

    def getParticipantsOfGroups(List groupNames, String groups) {
        def participantsArray = []

        groupNames.each {
            def participants = getParticipantsOfGroup(it, groups)
            participants.each {
                participantsArray.add(it)
            }
        }

        return participantsArray
    }
}
