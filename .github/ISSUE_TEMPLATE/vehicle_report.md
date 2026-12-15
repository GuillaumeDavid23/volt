---
name: Vehicle / OBD2 report
about: Share test results or raw OBD2 responses from a real vehicle
title: '[vehicle] '
labels: ['vehicle', 'obd2']
assignees: ''

---

<!--
Real-vehicle reports are the most useful contribution to VoltNav. Thank you!
VoltNav only sends read requests (services 01, 09, 22 and local AT commands).
Never paste a VIN, GPS track or anything that identifies you or your car.
-->

**Vehicle**
- Make, model, year:
- Battery (usable kWh, if known):
- Infotainment / software version, if known:

**Adapter**
- Brand and model (e.g. OBDLink MX+, vLinker MC+):
- Connection: Bluetooth Classic / BLE / other:

**What was tested**
- [ ] Adapter connects and initialises
- [ ] State of charge read
- [ ] Pack voltage read
- [ ] Values match the car's dashboard (give both values below)
- [ ] Reconnection after the car sleeps
- [ ] No warning appeared on the dashboard during the test

**Results**
| Reading | VoltNav value | Dashboard value | Car state (READY, charging, off) |
|---|---|---|---|
| State of charge | | | |
| Voltage | | | |

**Raw responses** (optional)
```
Paste raw ELM327 request/response lines here.
```

**Notes**
Anything unexpected, including dashboard warnings or adapter disconnections.
