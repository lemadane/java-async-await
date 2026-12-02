#!/usr/bin/env python3
"""Build a signed bundle and upload it with an explicit Central deployment name."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import urllib.parse
import uuid
import zipfile


def properties(path):
    if not path.exists():
        return {}
    return dict(line.strip().split('=', 1) for line in path.read_text().splitlines()
                if '=' in line and not line.lstrip().startswith(('#', '!')))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prepare-only', action='store_true', help='Build the bundle without uploading')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    version = properties(root / 'gradle.properties')['version']
    if 'SNAPSHOT' in version:
        parser.error('Central release requires a non-SNAPSHOT version')
    name = f'lemadane-java-async-await-{version}'
    modules = ['java-async-await-library', 'java-async-await-library-spring-boot-autoconfigure',
               'java-async-await-library-spring-boot-starter']
    output = root / 'build' / 'central'
    output.mkdir(parents=True, exist_ok=True)
    bundle = output / f'{name}.zip'
    with tempfile.TemporaryDirectory(prefix='async-central-') as staging:
        subprocess.run([str(root / 'gradlew'), '--no-daemon', '--no-configuration-cache',
                        '-PcentralRelease', '-PjavaToolchainVersion=25',
                        f'-Dmaven.repo.local={staging}', 'publishToMavenLocal'], cwd=root, check=True)
        with zipfile.ZipFile(bundle, 'w', zipfile.ZIP_DEFLATED) as archive:
            for module in modules:
                directory = Path(staging) / 'io/github/lemadane' / module / version
                for suffix in ('.pom', '.jar', '-sources.jar', '-javadoc.jar', '.module'):
                    artifact = directory / f'{module}-{version}{suffix}'
                    signature = artifact.with_name(artifact.name + '.asc')
                    for file in (artifact, signature):
                        if not file.is_file():
                            raise RuntimeError(f'Missing signed publication file: {file.name}')
                        relative = file.relative_to(staging).as_posix()
                        archive.write(file, relative)
                        if file == artifact:
                            data = file.read_bytes()
                            for algorithm in ('md5', 'sha1'):
                                archive.writestr(relative + '.' + algorithm,
                                                 hashlib.new(algorithm, data).hexdigest())
    print(f'Deployment name: {name}', flush=True)
    print(f'Signed bundle: {bundle}', flush=True)
    if args.prepare_only:
        return
    credentials = properties(Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')) / 'gradle.properties')
    def credential(key):
        value = os.environ.get('ORG_GRADLE_PROJECT_' + key) or credentials.get(key)
        if not value:
            raise RuntimeError(f'Missing Gradle credential: {key}')
        return value
    token = base64.b64encode((credential('mavenCentralUsername') + ':' +
                             credential('mavenCentralPassword')).encode()).decode()
    boundary = uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="{bundle.name}"\r\n'
            'Content-Type: application/octet-stream\r\n\r\n').encode() + bundle.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
    query = urllib.parse.urlencode({'name': name, 'publishingType': 'AUTOMATIC'})
    request = urllib.request.Request('https://central.sonatype.com/api/v1/publisher/upload?' + query,
                                    data=body, headers={'Authorization': 'Bearer ' + token,
                                    'Content-Type': 'multipart/form-data; boundary=' + boundary})
    with urllib.request.urlopen(request, timeout=120) as response:
        deployment_id = response.read().decode().strip()
    (output / 'deployment.json').write_text(json.dumps({'name': name, 'id': deployment_id}) + '\n')
    print(f'Upload accepted. Deployment ID: {deployment_id}. Check Central for validation and publication.')


if __name__ == '__main__':
    main()
