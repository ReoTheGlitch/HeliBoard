#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Adds the emoji of slang_en-emoji.txt to slang_en.combined as shortcuts, so they are suggested after the word.

python3 slang_en-emoji.py slang_en.combined slang_en-emoji.txt [output]   (output defaults to the input file)
Emoji shortcuts the script added before are replaced; a word that is not in the list is added as not_a_word.
Shortcut frequencies are 4 bits: 14, 13, 12… so the first emoji ranks highest; 15 is avoided, it would let
autocorrect replace the word with the emoji.
"""
import sys

TOP = 14
WORD_FREQUENCY = 120


def main(source, table, output=None):
    output = output or source
    extra = {}
    for line in open(table, encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        word, *emoji = line.split()
        extra[word] = emoji[:TOP]
    lines = open(source, encoding="utf-8").read().split("\n")
    out, seen, current = [], set(), None
    for line in lines:
        if line.startswith("  shortcut="):
            continue  # added by this script before
        out.append(line)
        if line.startswith(" word="):
            current = line[len(" word="):].split(",")[0]
            seen.add(current)
            for i, e in enumerate(extra.get(current, [])):
                out.append("  shortcut=%s,f=%d" % (e, TOP - i))
    while out and out[-1] == "":
        out.pop()
    for word in sorted(set(extra) - seen):
        out.append(" word=%s,f=%d,not_a_word=true" % (word, WORD_FREQUENCY))
        for i, e in enumerate(extra[word]):
            out.append("  shortcut=%s,f=%d" % (e, TOP - i))
    open(output, "w", encoding="utf-8").write("\n".join(out) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:4])
