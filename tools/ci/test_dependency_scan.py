import unittest
from scan_dependencies import scan

PACKAGE = {'ecosystem':'Maven', 'name':'example:fixture', 'version':'1.0'}

class ScannerTests(unittest.TestCase):
    def test_clean_response(self):
        self.assertEqual('passed', scan([PACKAGE], lambda _: {'results':[{}]})['status'])
    def test_paginated_finding_cannot_be_lost(self):
        replies=iter([{'results':[{'next_page_token':'page2'}]}, {'results':[{'vulns':[{'id':'TEST-ADVISORY'}]}]}])
        result=scan([PACKAGE], lambda _: next(replies))
        self.assertEqual('findings', result['status']); self.assertEqual('TEST-ADVISORY', result['findings'][0]['id'])
    def test_incomplete_response_is_not_a_pass(self):
        with self.assertRaises(ValueError): scan([PACKAGE], lambda _: {'results':[]})
        with self.assertRaises(ValueError): scan([], lambda _: {})
    def test_network_error_is_not_a_pass(self):
        def failed(_): raise OSError('Synthetic outage')
        with self.assertRaises(OSError): scan([PACKAGE], failed)

if __name__=='__main__': unittest.main()
