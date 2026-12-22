"""Gives the figure 1 and the space between words of Schibsted Grotesk a little more room.

In names such as "Lesson 1" the narrow 1 of the original stuck to the word before it.
Usage: python tools/adjust_font.py original.ttf app/src/main/res/font/schibstedgrotesk.ttf
"""
import sys

from fontTools.ttLib import TTFont

original, adjusted = sys.argv[1:]
font = TTFont(original)
widths = font["hmtx"]

glyph = font["glyf"]["one"]
glyph.coordinates.translate((52, 0))
glyph.recalcBounds(font["glyf"])
advance, left = widths["one"]
widths["one"] = (advance + 110, left + 52)

advance, left = widths["space"]
widths["space"] = (advance + 44, left)

font.save(adjusted)
