# Присідання (не підключено і не зібрано)

Проблема власника: бот не може присісти, щоб підійти до нього.
У `BotBrain` клавіша sneak не натискається, а `clearWay` вимагає 2 блоки висоти.

## Підключити в `BotBrain`
1. У `think`, після `give/fetch` і перед `idle`, коли `chore == null`:
   взяти ціль (гравець `target` для FOLLOW/PROTECT/ATTACK, або точка з `resumeCommand` "goto x y z")
   і викликати `Crouch.steer(client, self, ціль)`.
2. Якщо повернуло true: `BaritoneBridge.execute("stop")`, `lastPath = ""`,
   `interrupted = true` (щоб потім відновилась команда), `driving = drove = true`, `return`.
3. У `halt` додати `client.options.sneakKey.setPressed(false);`.

## Перевірити
Прохід 1.5 блока (плита зверху) прямо та з поворотом; бот не має залишатися присівши після виходу.
