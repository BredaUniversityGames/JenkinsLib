package com.buas

import com.buas.testing.StepsStub
import org.junit.Before
import org.junit.Test

class ParamsTest {

    StepsStub steps

    @Before
    void setUp() {
        steps = new StepsStub()
    }

    private Params params(Map overrides = [:]) { new Params(steps, overrides) }

    // ── value: override → previous → fallback ──

    @Test
    void overrideWinsOverPreviousAndFallback() {
        steps.params = [HOST: 'previous']
        assert params(HOST: 'override').value('HOST', 'fallback') == 'override'
    }

    @Test
    void previousWinsOverFallback() {
        steps.params = [HOST: 'previous']
        assert params().value('HOST', 'fallback') == 'previous'
    }

    @Test
    void fallbackWhenNeitherIsSet() {
        assert params().value('HOST', 'fallback') == 'fallback'
        assert params().value('HOST') == null
    }

    @Test
    void falseOverrideIsKept() {
        // The old `overrides.X ?: prev.X ?: false` dropped this override
        steps.params = [CLEAN: true]
        assert params(CLEAN: false).value('CLEAN', true) == false
    }

    @Test
    void falseAndEmptyPreviousValuesAreKept() {
        steps.params = [CLEAN: false, ARGS: '']
        assert params().value('CLEAN', true) == false
        assert params().value('ARGS', '--fast') == ''
    }

    @Test
    void nullOverrideFallsThrough() {
        steps.params = [HOST: 'previous']
        assert params(HOST: null).value('HOST', 'fallback') == 'previous'
    }

    @Test
    void worksWithoutPipelineParams() {
        steps.params = null
        assert params(null).value('HOST', 'fallback') == 'fallback'
    }

    // ── parameter builders ──

    @Test
    void strAndBoolUseTheResolvedDefault() {
        steps.params = [DRAFT: true]
        def p = params(HOST: 'ssl:custom:1666')

        assert p.str('HOST', 'ssl:default:1666', 'Host') ==
            [symbol: 'string', arguments: [name: 'HOST', defaultValue: 'ssl:custom:1666', description: 'Host']]
        assert p.bool('DRAFT', false, 'Draft') ==
            [symbol: 'booleanParam', arguments: [name: 'DRAFT', defaultValue: true, description: 'Draft']]
    }

    @Test
    void choiceTakesListFromChoicesOverrideAndPutsPreviousFirst() {
        steps.params = [PLATFORM: 'Win64']
        def choice = params(PLATFORM_CHOICES: ['Linux', 'Win64']).choice('PLATFORM', ['Win64', 'PS5'], 'Platform')

        assert choice.symbol == 'choice'
        assert choice.arguments.choices == ['Win64', 'Linux']
    }

    @Test
    void choicePlainOverrideBecomesTheDefault() {
        def choice = params(CONFIG: 'Shipping').choice('CONFIG', ['Development', 'Shipping'], 'Config')
        assert choice.arguments.choices == ['Shipping', 'Development']
    }

    @Test
    void choiceOverrideWinsOverPreviousValue() {
        steps.params = [CONFIG: 'Test']
        def choice = params(CONFIG: 'Shipping').choice('CONFIG', ['Development', 'Shipping', 'Test'], 'Config')
        assert choice.arguments.choices == ['Shipping', 'Development', 'Test']
    }

    @Test
    void choiceOverrideWorksWithChoicesOverride() {
        def choice = params(PLATFORM: 'Linux', PLATFORM_CHOICES: ['Win64', 'Linux']).choice('PLATFORM', ['Win64'], 'Platform')
        assert choice.arguments.choices == ['Linux', 'Win64']
    }

    @Test
    void choiceOverrideThatIsNotAChoiceFails() {
        try {
            params(CONFIG: 'Shiping').choice('CONFIG', ['Development', 'Shipping'], 'Config')
            assert false, 'expected an error'
        } catch (StepsStub.StepError e) {
            assert e.message == "CONFIG: 'Shiping' is not one of the choices: Development, Shipping"
        }
    }

    @Test
    void credOnlyPassesRequiredWhenGiven() {
        def p = params(CRED: 'my-cred')

        assert p.cred('CRED', 'SomeType', 'Credential').arguments ==
            [name: 'CRED', defaultValue: 'my-cred', credentialType: 'SomeType', description: 'Credential']
        assert p.cred('CRED', 'SomeType', 'Credential', true).arguments.required == true
    }

    // ── reorderChoices ──

    @Test
    void reorderMovesPreviousToTheFront() {
        assert Params.reorderChoices(['patch', 'minor', 'major'], 'major') == ['major', 'patch', 'minor']
    }

    @Test
    void reorderKeepsOrderWhenPreviousIsMissingOrUnknown() {
        assert Params.reorderChoices(['patch', 'minor'], null) == ['patch', 'minor']
        assert Params.reorderChoices(['patch', 'minor'], 'huge') == ['patch', 'minor']
    }

    // ── plain maps → Jenkins parameters ──

    @Test
    void paramsAreBuiltAsPlainMapsWithoutCallingJenkins() {
        def p = params()
        p.str('HOST', 'h', 'Host')
        p.choice('CONFIG', ['A'], 'Config')
        // Only plain maps: the sandbox blocks reading Jenkins' parameter objects
        assert steps.calls.isEmpty()
        assert p.str('HOST', 'h', 'Host') instanceof Map
    }

    @Test
    void uniqueKeepsTheFirstParameterWithEachName() {
        def list = [Params.param('string', [name: 'A', defaultValue: '1']),
                    Params.param('string', [name: 'B']),
                    Params.param('string', [name: 'A', defaultValue: '2'])]
        assert Params.unique(list)*.arguments == [[name: 'A', defaultValue: '1'], [name: 'B']]
    }

    @Test
    void toJenkinsCallsTheMatchingStepForEachUniqueParameter() {
        def jenkins = new Expando()
        ['string', 'booleanParam', 'choice', 'credentials'].each { String symbol ->
            jenkins.setProperty(symbol) { Map args -> symbol + ':' + args.name }
        }
        def list = [Params.param('string', [name: 'A']),
                    Params.param('booleanParam', [name: 'B']),
                    Params.param('choice', [name: 'C']),
                    Params.param('credentials', [name: 'D']),
                    Params.param('string', [name: 'A'])]

        assert Params.toJenkins(jenkins, list) == ['string:A', 'booleanParam:B', 'choice:C', 'credentials:D']
    }

    @Test
    void toJenkinsRejectsAnUnknownType() {
        try {
            Params.toJenkins(steps, [Params.param('password', [name: 'P'])])
            assert false, 'expected an error'
        } catch (StepsStub.StepError e) {
            assert e.message.contains("Unknown parameter type 'password' for P")
        }
    }
}
