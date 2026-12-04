"""Query resolved Maven versions against OSV; errors and findings fail the check."""
import json
from pathlib import Path
import sys
import urllib.request

def query(payload):
    request = urllib.request.Request('https://api.osv.dev/v1/querybatch',
        data=json.dumps(payload).encode(), headers={'Content-Type':'application/json'}, method='POST')
    with urllib.request.urlopen(request, timeout=45) as response:
        body = response.read(4_000_001)
    if len(body) > 4_000_000: raise ValueError('Oversize OSV response')
    return json.loads(body)

def scan(packages, request=query):
    if not packages: raise ValueError('Empty dependency inventory')
    findings = []
    for offset in range(0, len(packages), 100):
        pending = [(p, {'package':{'ecosystem':p['ecosystem'], 'name':p['name']}, 'version':p['version']})
                   for p in packages[offset:offset+100]]
        pages = 0
        while pending:
            pages += 1
            if pages > 100: raise ValueError('OSV pagination limit')
            result = request({'queries':[q for _, q in pending]}).get('results')
            if not isinstance(result, list) or len(result) != len(pending): raise ValueError('Incomplete OSV response')
            again = []
            for (package, q), answer in zip(pending, result):
                if not isinstance(answer, dict) or answer.get('error'): raise ValueError('Invalid OSV result')
                vulnerabilities = answer.get('vulns', [])
                if not isinstance(vulnerabilities, list): raise ValueError('Invalid OSV vulnerabilities')
                for advisory in vulnerabilities:
                    if not isinstance(advisory.get('id'), str): raise ValueError('Invalid advisory')
                    findings.append({'package':package, 'id':advisory['id']})
                if answer.get('next_page_token'): again.append((package, {**q, 'page_token':answer['next_page_token']}))
            pending = again
    return {'status':'findings' if findings else 'passed', 'packagesScanned':len(packages), 'findings':findings}

def main():
    destination = Path('build/reports/dependency-scan.json')
    destination.parent.mkdir(parents=True, exist_ok=True)
    try:
        report = scan(json.loads(Path('build/reports/dependencies.json').read_text())['packages'])
    except Exception as error:
        report = {'status':'error', 'errorType':type(error).__name__}
    destination.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps(report))
    return 0 if report['status']=='passed' else 1

if __name__=='__main__': sys.exit(main())
