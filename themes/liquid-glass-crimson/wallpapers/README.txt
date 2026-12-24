Drop any 1080p or 4K .jpg/.png wallpapers into this folder, named in order:
  01-main.jpg
  02-second.jpg
  03-third.jpg

Filenames may only use letters, digits, '.', '_' and '-' (no spaces).

When you push this theme with:
  TV_HOST=<YOUR_TV_IP>:5555 bash tools/theme.sh themes/liquid-glass-crimson

1. Your wallpapers are pushed untouched (32-bit ARGB_8888, zero dimming or re-compression).
2. If you add 2 or more wallpapers here, the Wallpaper Switcher button automatically appears
   in the top-right bar on Home: 1 click crossfades to the next wallpaper and automatically
   extracts its dominant accent color to smoothly re-theme the entire Liquid Glass UI!
