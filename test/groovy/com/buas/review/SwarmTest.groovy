package com.buas.review

import com.buas.testing.StepsStub
import org.junit.Before
import org.junit.Test

class SwarmTest {

    StepsStub steps
    Swarm swarm
    Map files = [:]

    static final Map AUTH = [user: 'builder', ticket: 'ABC123', swarmUrl: 'https://swarm.example.com']

    @Before
    void setUp() {
        steps = new StepsStub()
        swarm = new Swarm(steps)
        steps.handlers.pwd = { Map args -> 'C:\\ws@tmp' }
        steps.handlers.writeFile = { Map args -> files[args.file] = args.text }
        steps.handlers.bat = { Map args -> args.returnStdout ? '{"review":{"id":42,"author":"alice"}}' : 0 }
    }

    private List<String> scripts() { steps.callsTo('bat').collect { it.args[0].script } }

    @Test
    void createReviewSendsEachReviewerAsItsOwnValue() {
        swarm.createReview(AUTH + [changelistId: 1234, participants: ['bob', 'carol']])

        def script = scripts()[0]
        assert script.startsWith('@curl -s -S -f -u "%SWARM_AUTH%" -X POST ')
        assert script.contains('--data-urlencode "change@C:\\ws@tmp\\swarm-data-0.txt"')
        assert script.contains('--data-urlencode "reviewers[]@C:\\ws@tmp\\swarm-data-1.txt"')
        assert script.contains('--data-urlencode "reviewers[]@C:\\ws@tmp\\swarm-data-2.txt"')
        assert script.endsWith('"https://swarm.example.com/api/v9/reviews/"')
        assert files.values() as List == ['1234', 'bob', 'carol']
    }

    @Test
    void ticketIsPassedAsAnEnvironmentVariableNotInTheScript() {
        swarm.createReview(AUTH + [changelistId: 1])

        assert steps.callsTo('withEnv')[0].args[0] == ['SWARM_AUTH=builder:ABC123']
        assert !scripts()[0].contains('ABC123')
    }

    @Test
    void reviewIdAndAuthorComeFromTheJsonResponse() {
        def response = swarm.createReview(AUTH + [changelistId: 1])

        assert swarm.getReviewID(response) == 42
        assert swarm.getReviewAuthor(response) == 'alice'
        // Text before the JSON (e.g. an echoed command) is skipped
        assert swarm.getReviewID('C:\\ws>curl ...\n{"review":{"id":7}}') == 7
    }

    @Test
    void commentBodyGoesThroughAFileSoSpecialCharactersAreSafe() {
        def body = 'Build "7" failed: 100% & <done>'
        swarm.comment(AUTH + [reviewId: 42, comment: body])

        assert scripts()[0].contains('--data-urlencode "body@C:\\ws@tmp\\swarm-data-1.txt"')
        assert !scripts()[0].contains('failed')
        assert files['C:\\ws@tmp\\swarm-data-0.txt'] == 'reviews/42'
        assert files['C:\\ws@tmp\\swarm-data-1.txt'] == body
    }

    @Test
    void stateChangesUsePatch() {
        swarm.approve(AUTH + [reviewId: 42])

        assert scripts()[0].contains('-X PATCH --data-urlencode "state@')
        assert scripts()[0].endsWith('"https://swarm.example.com/api/v9/reviews/42/state/"')
        assert files.values() as List == ['approved']
    }

    @Test
    void executeGetsTheTicketFromThePerforceModule() {
        steps.handlers.bat = { Map args ->
            if (args.script.contains('login -ap')) return 'User builder ticket expires...\r\nTICKET99\r\n'
            args.returnStdout ? '{"review":{"id":5,"author":"dave"}}' : 0
        }
        def ctx = [changelist: 777]

        swarm.execute([P4_CREDENTIAL: 'p4', P4_HOST: 'ssl:p4.example.com:1666',
                       SWARM_USER: 'builder', SWARM_URL: 'https://swarm.example.com'], ctx)

        assert steps.callsTo('withEnv').any { it.args[0] == ['SWARM_AUTH=builder:TICKET99'] }
        assert ctx.reviewId == 5
        assert ctx.reviewAuthor == 'dave'
        assert ctx.swarmUrl == 'https://swarm.example.com'
    }
}
