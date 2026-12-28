"""Reads the labels printed beside the grids: Vinci stations (number, name) and Cofiroute lines."""

import re

# Page of the ASF guide -> its motorways.
HDR = {
    7: "A7 A8 A9 A46 A54 A709",
    8: "A7 A9 A46 A54 A61 A62 A66 A75",
    9: "A9 A61 A62 A66 A75 A709 A68 A680",
    10: "A61 A62 A20 A64 A65",
    11: "A63 A20 A89",
    12: "A10 A83 A837 A87 A11",
    13: "A11 A28 A81 A85 A10 A13 A88",
    14: "A72 A89 A10 A19 A6 A71 A85 A5 A26 A4 A31 A36 A39 A40 A52 A719 A79 A714",
    15: "A89 A10 A19 A6 A71 A5 A26 A4 A31 A36 A39 A40 A42 A43 A46 A48 A49 A41 A432 A404 A406 A77 A311 A391 A430 A410 A719 A79 A714 A34 A344",
}
# Cofiroute line: entry (road, number, name), exit, five classes.
rx = re.compile(
    r"^\s*(A\d+|N\d+)\s+(\S+)\s+(.+?)\s{2,}(A\d+|N\d+)\s+(\S+)\s+(.+?)\s{2,}([\d,]+) €\s+([\d,]+) €\s+([\d,]+) €\s+([\d,]+) €\s+([\d,]+) €"
)


def lab(ls):
    num = None
    name = []
    for t in ls:
        t = t.strip()
        m = re.match(r"^(\d+(?:\.\d+)?[ab]?)(?=\D|$)\s*(.*)$", t)
        if m and num is None:
            num = m[1]
            t = m[2].strip()
        if re.match(r"^A\d+$", t):
            continue
        t = re.sub(r"A\d{2,3}$", "", t).strip()
        if t:
            name.append(t)
    return (num or "", " ".join(name))
