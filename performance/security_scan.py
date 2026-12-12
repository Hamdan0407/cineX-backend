"""Query OSV for Maven coordinates from dependency:list; no credentials are read."""
import json
import pathlib
import re
import sys
import urllib.request
from datetime import datetime, timezone

source, destination = map(pathlib.Path, sys.argv[1:3])
coordinates = sorted(set(re.findall(r'^\s+([\w.\-]+):([\w.\-]+):jar:([^:\s]+):(?:compile|runtime)', source.read_text(), re.M)))
result = {'scanner': 'CineX OSV API client v1 (Python stdlib)', 'date': datetime.now(timezone.utc).isoformat(), 'packages': len(coordinates), 'findings': [], 'errors': []}
for offset in range(0, len(coordinates), 50):
    batch = coordinates[offset:offset+50]
    payload = {'queries': [{'package': {'ecosystem': 'Maven', 'name': g+':'+a}, 'version': v} for g,a,v in batch]}
    try:
        request = urllib.request.Request('https://api.osv.dev/v1/querybatch', data=json.dumps(payload).encode(), headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(request, timeout=30) as response:
            answers = json.load(response)['results']
        for coordinate, answer in zip(batch, answers):
            for vuln in answer.get('vulns', []):
                result['findings'].append({'package': ':'.join(coordinate), 'id': vuln['id']})
    except Exception as error:
        result['errors'].append({'batch': offset, 'error': str(error)})
destination.write_text(json.dumps(result, indent=2))
print(json.dumps(result, indent=2))
sys.exit(2 if result['errors'] else 1 if result['findings'] else 0)
