"""Decrypt only inside the CI temporary directory; never print private material."""
import io
import os
from pathlib import Path
import subprocess
import tempfile
import pyzipper

root = Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory(prefix='ezcd-sign-', dir=os.environ['RUNNER_TEMP']) as tmp:
    folder = Path(tmp)
    with pyzipper.AESZipFile(root / 'ezCD-private-signing-backup---.zip') as outer:
        outer.setpassword(os.environ['EZCD_SIGNING_ARCHIVE_PASSWORD'].encode())
        nested = next(n for n in outer.namelist() if n.endswith('.zip'))
        with pyzipper.AESZipFile(io.BytesIO(outer.read(nested))) as inner:
            for name in ('ezcd-release.p12', 'password.txt'):
                path = folder / name
                path.write_bytes(inner.read(name))
                path.chmod(0o600)
    tools = Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0'
    out = root / 'dist'
    version = (out / 'version.txt').read_text().strip()
    apk = out / f'ezCD-{version}.apk'
    subprocess.run([str(tools / 'apksigner'), 'sign', '--ks', str(folder / 'ezcd-release.p12'),
                    '--ks-key-alias', 'ezcd', '--ks-pass', 'file:' + str(folder / 'password.txt'),
                    '--out', str(apk), str(out / f'ezCD-{version}-unsigned.apk')], check=True)
    verified = subprocess.check_output([str(tools / 'apksigner'), 'verify', '--print-certs', str(apk)], text=True)
    if 'd672ccba0f93424c5638f39ccee5ed24e8056e7ced76f0acc11377fa0c76e628' not in verified:
        apk.unlink()
        raise RuntimeError('Unexpected signing certificate')
    subprocess.run([str(tools / 'zipalign'), '-c', '-P', '16', '4', str(apk)], check=True)
    (out / f'ezCD-{version}-unsigned.apk').unlink()
