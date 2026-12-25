"""Builds app/src/main/assets/touch_layout/traditional_simplified.txt from OpenCC's TSCharacters.txt.

usage: make_chinese_table.py TSCharacters.txt traditional_simplified.txt

The result lists pairs of characters: traditional, simplified, traditional, simplified ...
"""
import pathlib, sys

pairs = []
for line in pathlib.Path(sys.argv[1]).read_text(encoding="utf-8").splitlines():
    traditional, simplified = line.split("\t")[0], line.split("\t")[1].split(" ")[0]
    # Characters outside of the basic plane do not occur in names and would need two chars
    if traditional != simplified and ord(traditional) < 0x10000 and ord(simplified) < 0x10000:
        pairs.append(traditional + simplified)
pathlib.Path(sys.argv[2]).write_text(
    "# From OpenCC (https://github.com/BYVoid/OpenCC), Apache License 2.0. Pairs: traditional, simplified.\n"
    + "".join(pairs) + "\n", encoding="utf-8")
print(len(pairs), "pairs")
