"""Regression tests for the release checks. No signing material or device needed."""
import contextlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_android as gate


class ReleaseGateTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.source = root / 'source'
        self.source.write_bytes(b'current')
        attrs = patch.multiple(gate, RECEIPT=root / 'proof', CHECKED=root / 'run',
                               UNSIGNED=root / 'unsigned.apk', inputs=lambda: gate.digest(self.source))
        attrs.start()
        self.addCleanup(attrs.stop)
        env = patch.dict(os.environ, GRADLE_BIN='test-gradle')
        env.start()
        self.addCleanup(env.stop)
        gate.UNSIGNED.write_bytes(b'apk')
        self.metadata = root / 'output-metadata.json'
        self.metadata.write_text('{"applicationId":"tv.nature.home","variantName":"release",'
                                 '"elements":[{"outputFile":"unsigned.apk"}]}', encoding='utf-8')

    def build(self, change=None):
        def fake_gradle(args, cwd, env, check):
            gate.CHECKED.write_text(env['KTV_CHECK_RUN'], encoding='ascii')
            if change:
                change()
        with patch.object(gate.subprocess, 'run', side_effect=fake_gradle):
            gate.build()

    def test_exact_input_only(self):
        with self.assertRaises(SystemExit):
            gate.check_signing_input()
        self.build()
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            gate.check_signing_input()
        self.assertEqual(gate.digest(gate.UNSIGNED), output.getvalue().strip())
        gate.UNSIGNED.write_bytes(b'other apk')
        with self.assertRaises(SystemExit):
            gate.check_signing_input()
        gate.UNSIGNED.write_bytes(b'apk')
        self.source.write_bytes(b'new source')
        with self.assertRaises(SystemExit):
            gate.check_signing_input()

    def test_failed_or_skipped_build_revokes_previous_result(self):
        self.build()
        with patch.object(gate.subprocess, 'run', side_effect=OSError('build failed')):
            with self.assertRaises(OSError):
                gate.build()
        self.assertFalse(gate.RECEIPT.exists())
        self.build()
        with patch.object(gate.subprocess, 'run'), self.assertRaises(SystemExit):
            gate.build()
        self.assertFalse(gate.RECEIPT.exists())

    def test_source_change_during_build(self):
        with self.assertRaises(SystemExit):
            self.build(lambda: self.source.write_bytes(b'changed'))
        self.assertFalse(gate.RECEIPT.exists())

    def test_old_unsigned_file_cannot_stand_in_for_another_output(self):
        self.metadata.write_text('{"applicationId":"tv.nature.home","variantName":"release",'
                                 '"elements":[{"outputFile":"app-release.apk"}]}', encoding='utf-8')
        with self.assertRaises(SystemExit):
            self.build()
        self.assertFalse(gate.RECEIPT.exists())

    def test_online_upgrade_notices_are_bound_to_reviewed_dependency_versions(self):
        config = gate.ROOT / 'tools'
        known = json.loads((config / 'android-lint-known.json').read_text(encoding='utf-8'))['app']
        limits = json.loads((config / 'android-quality.json').read_text(encoding='utf-8'))['lint']['app']
        report = ET.Element('issues')
        # Offline lint does not query repositories. Simulate the online findings too.
        for line in ('compileSdk 34', "compileOnly 'androidx.annotation:annotation-jvm:1.9.1'",
                     "implementation 'androidx.media3:media3-exoplayer:1.4.1'",
                     "implementation 'androidx.media3:media3-exoplayer-hls:1.4.1'",
                     "implementation 'com.google.zxing:core:3.5.3'",
                     "testImplementation 'org.robolectric:robolectric:4.14.1'"):
            rule = 'NewerVersionAvailable' if 'org.robolectric:' in line or 'com.google.zxing:' in line else 'GradleDependency'
            warning = ET.SubElement(report, 'issue', id=rule, severity='Warning', errorLine1=line)
            ET.SubElement(warning, 'location', file='build.gradle')
        self.assertEqual([], gate.lint_errors(gate.APP, report, limits, known))
        qr = report.findall('issue')[-2]
        current = qr.get('errorLine1')
        qr.set('errorLine1', "implementation 'com.google.zxing:core:3.6.0'")
        self.assertTrue(gate.lint_errors(gate.APP, report, limits, known))
        qr.set('errorLine1', current)
        warning.set('errorLine1', "testImplementation 'org.robolectric:robolectric:4.14.2'")
        self.assertTrue(gate.lint_errors(gate.APP, report, limits, known))
        warning.set('errorLine1', line)
        warning.set('severity', 'Error')
        self.assertTrue(gate.lint_errors(gate.APP, report, limits, known))

    def test_lint_replacement_does_not_hide_behind_same_count(self):
        report = ET.fromstring('<issues><issue id="SetTextI18n" severity="Warning" '
                               'errorLine1="caption.setText(a+b)"><location file="src/A.java" '
                               'line="7"/></issue></issues>')
        issue = report.find('issue')
        location = issue.find('location')
        known = [gate.lint_key(gate.APP, issue)]

        def errors():
            return gate.lint_errors(gate.APP, report, {'SetTextI18n': 1}, known)

        location.set('line', '25')
        self.assertEqual([], errors())
        location.set('file', 'src/B.java')
        self.assertTrue(errors())
        location.set('file', 'src/A.java')
        issue.set('errorLine1', 'other.setText(a+b)')
        self.assertTrue(errors())
        issue.set('severity', 'Fatal')
        self.assertTrue(errors())


if __name__ == '__main__':
    unittest.main(buffer=True)
