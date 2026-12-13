import importlib.util
from pathlib import Path
import unittest


spec = importlib.util.spec_from_file_location('verify_live_qa', Path(__file__).with_name('verify-live-qa.py'))
verifier = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verifier)
CLASS = verifier.CLASSES['diagnostics']
METHOD = 'testNormalStartupPreservesCandidateAndCompletesNativeInitialization'


def transcript(fields, code=0):
    return ('\n'.join('INSTRUMENTATION_STATUS: ' + key + '=' + value for key, value in fields)
            + '\nINSTRUMENTATION_STATUS_CODE: 2\n'
            + 'INSTRUMENTATION_STATUS: class=' + CLASS + '\n'
            + 'INSTRUMENTATION_STATUS: test=' + METHOD + '\n'
            + 'INSTRUMENTATION_STATUS_CODE: ' + str(code) + '\n'
            + ('OK (1 test)\n' if code == 0 else '')
            + 'INSTRUMENTATION_CODE: -1\n')


class LiveQaDiagnosticParserTests(unittest.TestCase):
    def test_fixed_stage_and_boolean_flags_are_preserved(self):
        result = verifier.parse(transcript([
            ('identityPhase', 'REGISTERED'), ('signerStage', 'HTTP_CALLBACK_MISSING'),
            ('validationStage', 'EPISODES_SIGNER_INITIALIZE'), ('registrationAttempts', '1'),
            ('afterLoadHttpManager', 'true'), ('afterEnvironmentHttpManager', 'false'),
            ('afterSdkHttpManager', 'false'), ('certificateRequested', 'false'),
        ], code=-1), CLASS, [METHOD])
        self.assertFalse(result['ok'])
        self.assertEqual(result['diagnostics'][0], {
            'identityPhase': 'REGISTERED', 'signerStage': 'HTTP_CALLBACK_MISSING',
            'validationStage': 'EPISODES_SIGNER_INITIALIZE', 'registrationAttempts': 1,
            'afterLoadHttpManager': True, 'afterEnvironmentHttpManager': False,
            'afterSdkHttpManager': False, 'certificateRequested': False,
        })

    def test_unknown_fields_and_unbounded_or_nonlabel_values_are_discarded(self):
        result = verifier.parse(transcript([
            ('identityPhase', 'COMMITTED'), ('unrecognizedField', 'PRIVATE'),
            ('signerStage', 'PRIVATE?query=value'), ('businessCode', '1234567890'),
            ('certificatePresent', 'PRIVATE'),
        ]), CLASS, [METHOD])
        self.assertTrue(result['ok'])
        self.assertEqual(result['diagnostics'], [{'identityPhase': 'COMMITTED'}])

    def test_success_requires_the_expected_test_and_terminal_records(self):
        valid = transcript([('signerStage', 'READY')])
        self.assertTrue(verifier.parse(valid, CLASS, [METHOD])['ok'])
        self.assertFalse(verifier.parse(valid.replace('OK (1 test)', ''), CLASS, [METHOD])['ok'])
        self.assertFalse(verifier.parse(valid, CLASS, ['testOtherMethod'])['ok'])

    def test_actual_surface_and_clock_evidence_are_kept_without_media_or_identifiers(self):
        result = verifier.parse(transcript([
            ('journeyStage', 'actual-playback'), ('journeySucceeded', 'true'),
            ('surfaceChanged', 'true'), ('surfaceNonBlank', 'true'),
            ('positionAdvanceMillis', '1300'), ('observationMillis', '1500'),
            ('unrecognizedMediaField', 'PRIVATE'),
        ]), CLASS, [METHOD])
        self.assertTrue(result['ok'])
        self.assertEqual(result['diagnostics'], [{
            'journeyStage': 'actual-playback', 'journeySucceeded': True,
            'surfaceChanged': True, 'surfaceNonBlank': True,
            'positionAdvanceMillis': 1300, 'observationMillis': 1500,
        }])

    def test_quick_settings_live_fields_are_fixed_flags_and_counts_only(self):
        result = verifier.parse(transcript([
            ('journeyStage', 'quick-settings'), ('journeySucceeded', 'true'),
            ('quickControlsVisible', 'true'), ('quickSameWindow', 'true'),
            ('quickNoWholeWindowDim', 'true'), ('quickPlayingUnchanged', 'true'),
            ('quickGeometryBounded', 'true'), ('qualityChoiceNoReload', 'true'),
            ('speedChoiceNoReload', 'true'), ('speedApplied', 'true'),
            ('speedChoicePersisted', 'true'), ('playbackIntentUnchanged', 'true'),
            ('quickControlHeight', '112'), ('quickWindowHeight', '1080'),
            ('speedTargetIndex', '1'), ('qualityTargetIndex', '1'),
            ('quickControlHeight', '1000000000'), ('unrecognizedQuickBody', 'PRIVATE'),
        ]), CLASS, [METHOD])
        self.assertTrue(result['ok'])
        self.assertEqual(result['diagnostics'], [{
            'journeyStage': 'quick-settings', 'journeySucceeded': True,
            'quickControlsVisible': True, 'quickSameWindow': True,
            'quickNoWholeWindowDim': True, 'quickPlayingUnchanged': True,
            'quickGeometryBounded': True, 'qualityChoiceNoReload': True,
            'speedChoiceNoReload': True, 'speedApplied': True,
            'speedChoicePersisted': True, 'playbackIntentUnchanged': True,
            'quickControlHeight': 112, 'quickWindowHeight': 1080,
            'speedTargetIndex': 1, 'qualityTargetIndex': 1,
        }])

    def test_quick_flags_require_journey_and_quality_requires_quick(self):
        with self.assertRaisesRegex(RuntimeError, 'journey'):
            verifier.journey_flags(('signer',), verify_quick=True)
        with self.assertRaisesRegex(RuntimeError, 'verify-quick'):
            verifier.journey_flags(('journey',), verify_quick_quality=True)
        self.assertEqual(verifier.journey_flags(('journey',)), [])
        self.assertEqual(verifier.journey_flags(('journey',), verify_quick=True),
                         ['-e', 'verifyQuick', 'true'])
        self.assertEqual(verifier.journey_flags(('journey',), verify_quick=True,
                                              verify_quick_quality=True),
                         ['-e', 'verifyQuick', 'true', '-e', 'verifyQuickQuality', 'true'])

    def test_selected_related_ui_index_is_kept_without_assuming_the_first_result(self):
        result = verifier.parse(transcript([
            ('journeyStage', 'search-results'), ('journeySucceeded', 'true'),
            ('firstTitleLiterallyMatchesQuery', 'false'), ('allTitlesLiterallyMatchQuery', 'false'),
            ('literalTitleMatchCount', '5'), ('selectedResultIndex', '2'),
            ('selectedQueryRelated', 'true'), ('selectedResultIdentity', 'PRIVATE'),
        ]), CLASS, [METHOD])
        self.assertTrue(result['ok'])
        self.assertEqual(result['diagnostics'], [{
            'journeyStage': 'search-results', 'journeySucceeded': True,
            'firstTitleLiterallyMatchesQuery': False, 'allTitlesLiterallyMatchQuery': False,
            'literalTitleMatchCount': 5, 'selectedResultIndex': 2,
            'selectedQueryRelated': True,
        }])


if __name__ == '__main__':
    unittest.main()
