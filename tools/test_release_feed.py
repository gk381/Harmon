import tempfile, unittest, hashlib
from pathlib import Path
from release_feed import feed, metadata, valid_repo
from check_release import check_previous

class ReleaseFeedTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); self.apk=Path(self.tmp.name)/'test.apk'; self.apk.write_bytes(b'test only'); self.cert='a'*64
    def tearDown(self): self.tmp.cleanup()
    def test_metadata(self): self.assertEqual(metadata()[4], 'com.gaganatha.harmon'); self.assertGreater(metadata()[1], 0)
    def test_feed(self):
        data=feed('Example/Harmon',self.apk,self.cert)
        self.assertEqual(data['sha256'],hashlib.sha256(b'test only').hexdigest()); self.assertEqual(data['size'],9)
        version=metadata()[0]; self.assertEqual(data['apk'],f'https://github.com/Example/Harmon/releases/download/v{version}/Harmon-{version}.apk')
    def test_upstream_blocked(self):
        self.assertFalse(valid_repo('FlinnZee/hidara-android')); self.assertFalse(valid_repo('Example/..'))
        with self.assertRaises(ValueError): feed('FlinnZee/hidara-android',self.apk,self.cert)
    def test_bad_certificate(self):
        with self.assertRaises(ValueError): feed('Example/Harmon',self.apk,'not-a-certificate')
    def test_downgrade(self):
        current=feed('Example/Harmon',self.apk,self.cert)
        with self.assertRaises(ValueError): check_previous(current,current)
    def test_key_change(self):
        current=feed('Example/Harmon',self.apk,self.cert)
        with self.assertRaises(ValueError): check_previous(current,dict(current,versionCode=current['versionCode']-1,signingCertSha256='b'*64))
    def test_valid_previous(self):
        current=feed('Example/Harmon',self.apk,self.cert)
        check_previous(current,dict(current,versionCode=current['versionCode']-1))
if __name__=='__main__': unittest.main()
