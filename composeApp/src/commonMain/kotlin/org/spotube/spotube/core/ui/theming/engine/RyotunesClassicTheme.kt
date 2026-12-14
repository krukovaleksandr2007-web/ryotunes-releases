package org.spotube.spotube.core.ui.theming.engine

// Old Android palette. Theme tokens change appearance, not navigation or control sizes.
internal const val RYOTUNES_JSON = """
{
  "schema": "1.4.0",
  "id": "ryotunes-classic",
  "name": "Ryotunes Classic",
  "version": "1.0.0",
  "description": "Тёмное оформление Ryotunes с лаймовым акцентом.",
  "tokens": {
    "color": {
      "background": "#0a0c0b", "surface": "#131714", "inset": "#0d100e", "raised": "#1b1f1c",
      "text": "#f4f3ea", "muted": "#a9b0a7", "border": "#262c28", "highlight": "#b2e477",
      "accent": "#cbf38d", "accentTop": "#cbf38d", "accentBottom": "#cbf38d", "onAccent": "#192311",
      "success": "#cbf38d", "danger": "#ff9990", "scrim": "#00000099"
    },
    "shape": { "small": 8, "medium": 12, "large": 20 },
    "interaction": { "lighting": false },
    "surface": { "shadows": false, "glow": false }
  },
  "components": {
    "floatingPlayer": {
      "variants": {
        "root": { "base": { "background": "#1b1f1c", "shape": 14, "borderColor": "#262c28" } },
        "artwork": { "base": { "shape": 10, "background": "#2a3a2b" } }
      }
    },
    "expandedPlayer": {
      "variants": { "artwork": { "base": { "shape": 20, "background": "#2a3a2b" } } }
    }
  }
}
"""

/** Red glow follows the desktop Ryotunes YouTube accent (#ff2d2d), without changing navigation. */
internal const val RYOTUNES_RED_JSON = """
{
  "schema": "1.4.0", "id": "ryotunes-red", "name": "Ryotunes Red",
  "version": "1.0.0", "author": "Ryotunes", "description": "Красный градиент в стиле версии для ПК.",
  "tokens": {
    "color": {
      "background": "#0d090b", "surface": "#211217", "inset": "#160d11", "raised": "#301821",
      "text": "#fff3f4", "muted": "#c7aeb4", "border": "#48303a", "highlight": "#a44956",
      "accent": "#ff787f", "accentTop": "#ff9296", "accentBottom": "#ff6269", "onAccent": "#2b070c",
      "success": "#cbf38d", "danger": "#ff9f9f", "scrim": "#00000099"
    },
    "app": {
      "background": ["radial", 0.18, 0.0, 0.88, "#71202d", ["#39141e", 0.35], "#0d090b"],
      "panel": ["linear", 150, "#351620", "#191116"],
      "bevel": "#2b1820"
    },
    "shape": { "small": 8, "medium": 12, "large": 20 },
    "interaction": { "lighting": false },
    "surface": { "shadows": false, "glow": false }
  },
  "components": {
    "floatingPlayer": {
      "variants": {
        "root": { "base": { "background": ["linear", 95, "#461925", "#1b1017"], "shape": 14, "borderColor": "#56303b" } }
      }
    }
  }
}
"""
