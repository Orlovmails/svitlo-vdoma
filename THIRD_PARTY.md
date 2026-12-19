# Чужий код

## ukraine-energy-monitor

Читання графіків і довідників адрес (`Sources.java`, `Places.java`, `Pics.java`, `Html.java`, `SumyFont.java`) перенесено на Java з проєкту [fastiuk/ukraine-energy-monitor](https://github.com/fastiuk/ukraine-energy-monitor), автор Yevhen Fastiuk.

```text
MIT License

Copyright (c) 2026 Yevhen Fastiuk

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Сертифікати

`res/raw/roots.pem` містить публічні сертифікати ISRG Root X1, Sectigo Public Server Authentication Root R46, Certum Trusted Root CA та Certum DV TLS G2 R39 CA. Старі версії Android їх не знають, а сайти деяких операторів без них не відкриваються.
