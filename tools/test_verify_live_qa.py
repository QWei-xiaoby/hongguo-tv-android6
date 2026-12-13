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


if __name__ == '__main__':
    unittest.main()
