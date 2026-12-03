#!/usr/bin/env python3

"""send-event.py: Send events to OpenNMS via the REST API."""

import base64
import datetime
import urllib.request
import xml.etree.ElementTree as ET

class EventParameter:
    """An OpenNMS parameter"""
    def __init__(self, name, value):
        self.name = name
        self.value = value

class Event:
    """An OpenNMS event"""
    def __init__(self, uei):
        self.uei = uei
        self.interface = None
        self.source = "python_send_event"
        self.host = "localhost"
        self.time = None
        self.parameters = []

    def add_parameter(self, name, value):
        self.parameters.append(EventParameter(name, value))
    
    def to_xml(self):
        # Create the Event XML
        root = ET.Element('event')

        # UEI
        ET.SubElement(root, "uei").text = self.uei

        # Source
        ET.SubElement(root, "source").text = self.source

        # Time, expected format: ISO-8601 ("2019-10-08T10:00:00-00:00")
        time = self.time if self.time is not None else datetime.datetime.now(datetime.timezone.utc)
        ET.SubElement(root, "time").text = time.strftime("%Y-%m-%dT%H:%M:%S-00:00")

        # Host
        ET.SubElement(root, "host").text = self.host

        # Parameters
        if len(self.parameters) > 0:
            parms_el = ET.SubElement(root, "parms")
            for parameter in self.parameters:
                parm_el = ET.SubElement(parms_el, "parm")
                ET.SubElement(parm_el, "parmName").text = parameter.name
                ET.SubElement(parm_el, "value", type="string", encoding="text").text = parameter.value

        return ET.tostring(root, encoding="unicode")

def send_event(event):
    b64_creds = base64.b64encode(str.encode('{}:{}'.format('admin', 'admin').rstrip()))
    post_headers = {'Content-Type': 'application/xml', 'Authorization': 'Basic {}'.format(b64_creds.decode("utf-8"))}
    request = urllib.request.Request("http://localhost:8980/opennms/rest/events", data=event.to_xml().encode("utf-8"), headers=post_headers, method='POST')
    with urllib.request.urlopen(request) as r:
        response = r.read()

e = Event("uei.opennms.org/internal/discovery/newSuspect")
e.add_parameter("key", "value")
print("Sending event: {}".format(e.to_xml()))
send_event(e)

