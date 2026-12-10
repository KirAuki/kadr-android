"""WCAG 2.1 contrast of the 0.7 palette pairs (Theme.kt, MainActivity.kt). AA: text 4.5, large text 3, UI parts 3."""
def lin(c):
    c /= 255
    return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
def lum(h):
    r, g, b = (int(h[i:i + 2], 16) for i in (0, 2, 4))
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
def blend(fg, alpha, bg):
    f = [int(fg[i:i + 2], 16) for i in (0, 2, 4)]; b = [int(bg[i:i + 2], 16) for i in (0, 2, 4)]
    return ''.join(f'{round(alpha * x + (1 - alpha) * y):02X}' for x, y in zip(f, b))
def ratio(a, b):
    la, lb = sorted((lum(a), lum(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)
Ink, Card, Raised, Line = '101014', '1B1B23', '24242E', '30303B'
Main, Muted, Lime, Lav, Danger, StarOff, Nav = 'F5F4F8', 'AAA8BA', 'D9F68B', 'B9A8FF', 'F2A7B8', '55536A', '9996A7'
pairs = [
    ('Основной текст на фоне', Main, Ink, 4.5), ('Основной текст на карточке', Main, Card, 4.5),
    ('Вторичный текст на фоне', Muted, Ink, 4.5), ('Вторичный текст на карточке', Muted, Card, 4.5),
    ('Вторичный текст на RaisedColor', Muted, Raised, 4.5),
    ('Подпись вкладки (неактивная) на панели', Nav, Card, 4.5),
    ('Лайм на фоне (ссылки, «Почему?»)', Lime, Ink, 4.5), ('Ink на лайме (кнопка)', Ink, Lime, 4.5),
    ('Лаванда на карточке (жанровые чипы)', Lav, Card, 4.5), ('Лаванда на фоне', Lav, Ink, 4.5),
    ('Danger на фоне', Danger, Ink, 4.5),
    ('Пустая звезда на листе (UI, 3:1)', StarOff, Card, 3.0),
    ('Граница поля/чипа LineColor на фоне (UI, 3:1)', Line, Ink, 3.0),
    ('Граница LineColor на карточке (UI, 3:1)', Line, Card, 3.0),
    ('Карточка на фоне (граница карточки, 3:1)', Card, Ink, 3.0),
    ('Выбранная вкладка: лайм на лайм 7 % поверх карточки', Lime, blend(Lime, 0x13 / 255, Card), 4.5),
    ('Выбранная вкладка коллекции: лайм на LimeTint', Lime, '2B311F', 4.5),
    ('Неактивная кнопка: Ink 70 % на лайме 35 %', blend(Ink, .7, blend(Lime, .35, Card)), blend(Lime, .35, Card), 0),
]
for name, fg, bg, need in pairs:
    r = ratio(fg, bg)
    verdict = '' if not need else ('AA' if r >= need else f'НИЖЕ {need}')
    print(f'{r:5.2f}  {verdict:9} {name}  #{fg} / #{bg}')
