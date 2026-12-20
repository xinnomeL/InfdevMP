"""Fetch the published Ornithe Alpha mappings and verified original client JARs."""
from concurrent.futures import ThreadPoolExecutor
from hashlib import sha1
from io import BytesIO
import json
from pathlib import Path
import re
import urllib.error
from urllib.request import urlopen
import xml.etree.ElementTree as ET
from zipfile import ZipFile

MAVEN = 'https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2'
VERSIONS = 'https://raw.githubusercontent.com/OrnitheMC/mc-versions/gen2/data/version'
BUILD = Path(__file__).resolve().parent / 'build'
BETACRAFT = 'https://files.betacraft.uk/launcher/assets/versions'

def fetch(url):
    with urlopen(url, timeout=25) as response:
        return response.read()

def download(version, mirrors):
    metadata = json.loads(fetch(f'{VERSIONS}/{version}.json'))
    client = metadata['downloads']['client']
    port = BUILD / f'port-{version}'
    port.mkdir(parents=True, exist_ok=True)
    jar = port / 'game.jar'
    mappings = port / 'mappings.tiny'
    if not mappings.is_file():
        mapping_jar = fetch(f'{MAVEN}/{version}/calamus-intermediary-gen2-{version}.jar')
        with ZipFile(BytesIO(mapping_jar)) as archive:
            mappings.write_bytes(archive.read('mappings/mappings.tiny'))
    cache = port / 'version.json'
    url_verified = cache.is_file() and json.loads(cache.read_text(encoding='utf-8')).get('verifiedClientUrl')
    if not url_verified or not jar.is_file() or sha1(jar.read_bytes()).hexdigest() != client['sha1']:
        urls = [f'{BETACRAFT}/{version}.jar', *mirrors.get(client['size'], ()), client['url']]
        for url in dict.fromkeys(urls):
            try:
                data = fetch(url)
                if sha1(data).hexdigest() == client['sha1']:
                    jar.write_bytes(data)
                    url_verified = url
                    break
            except (OSError, urllib.error.URLError):
                continue
        if not url_verified:
            raise ValueError(f'Could not download the verified client for {version}')
    metadata['verifiedClientUrl'] = url_verified
    cache.write_text(json.dumps(metadata, indent=2), encoding='utf-8')
    return version, client['sha1'], metadata.get('releaseTime', '')[:10]

def main():
    versions = [node.text for node in ET.fromstring(fetch(f'{MAVEN}/maven-metadata.xml')).findall('.//version')]
    versions = sorted(version for version in versions if version.startswith('a1.'))
    mirrors = {}
    for name, size in re.findall(r'href="(a1\.[^"]+\.jar)"[^\n]+?\s(\d+)\s*$', fetch(BETACRAFT + '/').decode(), re.M):
        mirrors.setdefault(int(size), []).append(f'{BETACRAFT}/{name}')
    with ThreadPoolExecutor(max_workers=6) as pool:
        jobs = {version: pool.submit(download, version, mirrors) for version in versions}
        for version, job in jobs.items():
            try:
                print(*job.result(), flush=True)
            except (OSError, ValueError, KeyError) as failure:
                print(version, 'ERROR', failure, flush=True)

if __name__ == '__main__':
    main()
