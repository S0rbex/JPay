// Vyshnia Casino: the water behind the page. Poker chips and gold coins sink slowly through deep blue water, rocking
// like falling leaves and carried along by a gentle current; bubbles rise between them. (The light from the surface
// and the machine's glow are CSS layers, so the canvas only draws small things.) A pointer parts them like a hand in water and tips over the ones it touches. A win drops a splash behind the
// machine (casino.js fires "casino:win"): a flash, a ring, a rush of bubbles and a handful of new chips that fly out
// from behind the cabinet and sink away. Decoration only: hidden from screen readers, one still frame for reduced
// motion.
(() => {
    "use strict";

    const canvas = document.querySelector(".floor-canvas");
    const context = canvas && canvas.getContext ? canvas.getContext("2d") : null;
    if (!context) {
        return;
    }

    const still = window.matchMedia("(prefers-reduced-motion: reduce)");
    const machine = document.querySelector(".machine");

    // The cashier's chips: face, edge stripes, and the darker side you see when one tilts.
    const CHIPS = [
        { face: "#D64541", stripe: "#FFFFFF", side: "#8E2420" },
        { face: "#1B2142", stripe: "#FFFFFF", side: "#080B1C" },
        { face: "#6B3FA0", stripe: "#FFFFFF", side: "#3E2163" },
        { face: "#F3EBD3", stripe: "#D64541", side: "#A8986E" },
    ];
    const COINS = 0.42; // share of gold coins among the chips

    // Depths. Far things are small, soft and slow; near ones larger, sharp and quick. "Lens" ones sit right in front
    // of the eye: big, out of focus, faint, sinking fastest.
    const LAYERS = [
        { share: 0.38, size: [16, 22], alpha: 0.5, blur: 1, fall: 11, react: 0.55, current: 0.5 },
        { share: 0.33, size: [26, 34], alpha: 0.8, blur: 0.3, fall: 18, react: 0.8, current: 0.75 },
        { share: 0.22, size: [40, 52], alpha: 0.95, blur: 0, fall: 28, react: 1, current: 1 },
        { share: 0.07, size: [80, 120], alpha: 0.3, blur: 9, fall: 44, react: 0.35, current: 1.3 },
    ];

    const WATER = 1.6; // 1/s: how fast water drag brings anything back to its slow sinking
    const REACH = 160; // px around the pointer where the water parts
    const PUSH = 2400; // px/s² away from the pointer, at its centre
    const DRAG = 6; // 1/s: how strongly the water follows the pointer's own movement
    const SPRING = 9; // 1/s²: pull back to the path a thing was sinking along...
    const DAMPING = 4.2; // 1/s: ...settling softly
    const FURTHEST = 240; // px a thing can be pushed off its path
    const MOST_EXTRA = 50; // chips that wins may leave in the water at once; older ones fade out
    const MOST_BUBBLES = 160;

    const random = (min, max) => min + Math.random() * (max - min);

    let width = 0;
    let height = 0;
    let ratio = 1;
    let things = [];
    let bubbles = [];
    let specks = [];
    let ripples = [];
    let fadeIn = 0;
    let clock = 0;

    // ---------- Art: each look is drawn once into a small canvas, then only copied every frame ----------

    const cache = new Map();

    /** Draws the art sharp, then (for soft layers) blurs it as a whole into the sprite that gets copied. */
    const sprite = (key, size, blur, draw) => {
        if (cache.has(key)) {
            return cache.get(key);
        }
        const pad = Math.ceil(blur * 2.5) + 2;
        const side = size + pad * 2;
        const pixels = Math.ceil(side * ratio);
        const sharp = document.createElement("canvas");
        sharp.width = pixels;
        sharp.height = pixels;
        const g = sharp.getContext("2d");
        g.scale(ratio, ratio);
        draw(g, side / 2, size / 2);
        let art = sharp;
        if (blur > 0 && "filter" in g) {
            art = document.createElement("canvas");
            art.width = pixels;
            art.height = pixels;
            const soft = art.getContext("2d");
            soft.filter = `blur(${blur * ratio}px)`;
            soft.drawImage(sharp, 0, 0);
        }
        const made = { art, side };
        cache.set(key, made);
        return made;
    };

    const disc = (g, c, r) => {
        g.beginPath();
        g.arc(c, c, r, 0, Math.PI * 2);
    };

    /** A poker chip: coloured disc, eight stripes round the edge, a thin inner ring and a soft sheen. */
    const chipFace = (look) => (g, c, r) => {
        g.fillStyle = look.face;
        disc(g, c, r);
        g.fill();
        const edge = r * 0.83;
        const step = (Math.PI * 2 * edge) / 16;
        g.setLineDash([step * 0.95, step * 1.05]);
        g.lineWidth = r * 0.27;
        g.strokeStyle = look.stripe;
        disc(g, c, edge);
        g.stroke();
        g.setLineDash([]);
        g.lineWidth = Math.max(0.8, r * 0.05);
        g.globalAlpha = 0.6;
        disc(g, c, r * 0.58);
        g.stroke();
        g.globalAlpha = 1;
        g.fillStyle = "rgba(255, 255, 255, .07)";
        disc(g, c, r * 0.55);
        g.fill();
        const sheen = g.createRadialGradient(c - r * 0.45, c - r * 0.5, 0, c, c, r);
        sheen.addColorStop(0, "rgba(255, 255, 255, .3)");
        sheen.addColorStop(0.55, "rgba(255, 255, 255, 0)");
        g.fillStyle = sheen;
        disc(g, c, r);
        g.fill();
        g.lineWidth = 1;
        g.strokeStyle = "rgba(0, 0, 0, .25)";
        disc(g, c, r - 0.5);
        g.stroke();
    };

    const chipSide = (look) => (g, c, r) => {
        g.fillStyle = look.side;
        disc(g, c, r);
        g.fill();
        const step = (Math.PI * 2 * r) / 16;
        g.setLineDash([step * 0.95, step * 1.05]);
        g.lineWidth = r * 0.12;
        g.strokeStyle = look.stripe;
        g.globalAlpha = 0.7;
        disc(g, c, r * 0.94);
        g.stroke();
        g.setLineDash([]);
        g.globalAlpha = 1;
    };

    /** The casino's cherry, struck into the middle of a coin. */
    const cherry = (g, x, y, r, colour) => {
        g.fillStyle = colour;
        g.strokeStyle = colour;
        g.lineCap = "round";
        g.lineWidth = r * 0.09;
        g.beginPath();
        g.moveTo(x - r * 0.3, y + r * 0.12);
        g.quadraticCurveTo(x - r * 0.18, y - r * 0.32, x + r * 0.12, y - r * 0.56);
        g.moveTo(x + r * 0.3, y + r * 0.22);
        g.quadraticCurveTo(x + r * 0.2, y - r * 0.2, x + r * 0.12, y - r * 0.56);
        g.stroke();
        g.beginPath();
        g.arc(x - r * 0.3, y + r * 0.3, r * 0.25, 0, Math.PI * 2);
        g.arc(x + r * 0.3, y + r * 0.4, r * 0.25, 0, Math.PI * 2);
        g.fill();
        g.beginPath();
        g.ellipse(x + r * 0.36, y - r * 0.5, r * 0.25, r * 0.11, -0.45, 0, Math.PI * 2);
        g.fill();
    };

    /** A gold coin in the symbols' own gold, with a raised rim and the cherry. */
    const coinFace = (g, c, r) => {
        const gold = g.createRadialGradient(c - r * 0.35, c - r * 0.4, r * 0.05, c, c, r);
        gold.addColorStop(0, "#FFF3B0");
        gold.addColorStop(0.45, "#FFDA5C");
        gold.addColorStop(0.85, "#E6A417");
        gold.addColorStop(1, "#B87A0E");
        g.fillStyle = gold;
        disc(g, c, r);
        g.fill();
        g.lineWidth = r * 0.08;
        g.strokeStyle = "#B87A0E";
        disc(g, c, r * 0.84);
        g.stroke();
        g.lineWidth = r * 0.04;
        g.strokeStyle = "rgba(255, 248, 210, .8)";
        disc(g, c, r * 0.78);
        g.stroke();
        cherry(g, c - r * 0.03, c - r * 0.03, r * 0.62, "rgba(255, 248, 210, .75)");
        cherry(g, c + r * 0.03, c + r * 0.03, r * 0.62, "#A86B0B");
        cherry(g, c, c, r * 0.62, "#E6A417");
        g.lineWidth = 1;
        g.strokeStyle = "rgba(138, 85, 9, .9)";
        disc(g, c, r - 0.5);
        g.stroke();
    };

    const coinSide = (g, c, r) => {
        g.fillStyle = "#9A640C";
        disc(g, c, r);
        g.fill();
        g.lineWidth = r * 0.08;
        g.strokeStyle = "rgba(255, 218, 92, .5)";
        disc(g, c, r * 0.95);
        g.stroke();
    };

    /** The flash a coin gives as it tilts towards the light. */
    const coinShine = (g, c, r) => {
        const shine = g.createRadialGradient(c - r * 0.3, c - r * 0.35, 0, c, c, r);
        shine.addColorStop(0, "rgba(255, 255, 255, .95)");
        shine.addColorStop(0.5, "rgba(255, 250, 220, .35)");
        shine.addColorStop(1, "rgba(255, 250, 220, 0)");
        g.fillStyle = shine;
        disc(g, c, r);
        g.fill();
    };

    const dress = (thing) => {
        const blur = thing.layer.blur;
        const key = `${thing.coin ? "coin" : thing.look}:${LAYERS.indexOf(thing.layer)}:${thing.size}`;
        if (thing.coin) {
            thing.face = sprite(key + ":face", thing.size, blur, coinFace);
            thing.side = sprite(key + ":side", thing.size, blur, coinSide);
            thing.shine = sprite(key + ":shine", thing.size, blur, coinShine);
        } else {
            const look = CHIPS[thing.look];
            thing.face = sprite(key + ":face", thing.size, blur, chipFace(look));
            thing.side = sprite(key + ":side", thing.size, blur, chipSide(look));
            thing.shine = null;
        }
    };

    const bubbleArt = () => sprite("bubble", 24, 0, (g, c, r) => {
        const inside = g.createRadialGradient(c, c, r * 0.4, c, c, r);
        inside.addColorStop(0, "rgba(170, 205, 255, .04)");
        inside.addColorStop(1, "rgba(190, 220, 255, .22)");
        g.fillStyle = inside;
        disc(g, c, r);
        g.fill();
        g.lineWidth = 1.4;
        g.strokeStyle = "rgba(210, 230, 255, .6)";
        disc(g, c, r - 1);
        g.stroke();
        g.fillStyle = "rgba(255, 255, 255, .75)";
        g.beginPath();
        g.ellipse(c - r * 0.35, c - r * 0.4, r * 0.22, r * 0.12, -0.7, 0, Math.PI * 2);
        g.fill();
    });

    // ---------- Things in the water ----------

    const someLayer = () => {
        let roll = Math.random();
        for (const layer of LAYERS) {
            roll -= layer.share;
            if (roll < 0) {
                return layer;
            }
        }
        return LAYERS[0];
    };

    /** A chip or coin on this layer at (x, y), sinking. */
    const make = (layer, x, y, coin = Math.random() < COINS) => {
        const size = Math.round(random(layer.size[0], layer.size[1]) / 2) * 2;
        const thing = {
            layer,
            coin,
            look: Math.floor(Math.random() * CHIPS.length),
            size,
            x,
            y,
            vx: 0,
            vy: layer.fall,
            // Rocking like a falling leaf: side to side, tilting as it glides, sinking fastest mid-swing.
            sway: random(6, 18) * Math.max(0.6, size / 40),
            rock: random(0, Math.PI * 2),
            rockRate: random(0.55, 1.15),
            lean: random(0.35, 0.95),
            leanSwing: random(0.25, 0.5),
            // Some coins don't rock but turn over and over as they sink.
            tumble: coin && Math.random() < 0.5 ? random(0.7, 1.9) * (Math.random() < 0.5 ? -1 : 1) : 0,
            turnedOver: random(0, Math.PI * 2),
            flip: 0,
            flipRate: 0,
            angle: random(0, Math.PI * 2),
            spin: random(-0.2, 0.2),
            pace: random(0.8, 1.2),
            ox: 0,
            oy: 0,
            ovx: 0,
            ovy: 0,
            extra: false,
            born: 0,
            fading: 1,
            dying: false,
        };
        dress(thing);
        return thing;
    };

    const order = () => things.sort((a, b) => LAYERS.indexOf(a.layer) - LAYERS.indexOf(b.layer));

    const bubble = (x, y, vx, vy, r) => {
        bubbles.push({ x, y, vx, vy, r, wobble: random(0, Math.PI * 2), wobbleRate: random(2, 4) });
        if (bubbles.length > MOST_BUBBLES) {
            bubbles.shift();
        }
    };

    const fill = () => {
        const area = width * height;
        const wanted = Math.round(Math.max(28, Math.min(90, area / 16000)));
        const regular = things.filter((t) => !t.extra);
        while (regular.length < wanted) {
            regular.push(make(someLayer(), random(0, width), random(-60, height)));
        }
        regular.length = wanted;
        things = regular.concat(things.filter((t) => t.extra));
        order();

        const speckCount = Math.round(area / 22000);
        while (specks.length < speckCount) {
            specks.push({ x: random(0, width), y: random(0, height), size: random(0.8, 2),
                alpha: random(0.08, 0.3), fall: random(3, 8) });
        }
        specks.length = speckCount;

        if (bubbles.length === 0) {
            for (let i = 0; i < area / 80000; i++) {
                bubble(random(0, width), random(height * 0.2, height), 0, -40, random(1.5, 4.5));
            }
        }
    };

    // ---------- Sizing ----------

    const resize = () => {
        const newRatio = Math.min(window.devicePixelRatio || 1, 2);
        width = window.innerWidth;
        height = window.innerHeight;
        canvas.width = Math.round(width * newRatio);
        canvas.height = Math.round(height * newRatio);
        if (newRatio !== ratio) {
            ratio = newRatio;
            cache.clear();
            things.forEach(dress);
        }
        fill();
    };

    // ---------- Ripples ----------

    const ripple = (x, y, reach, life, colour, strength, lineWidth, delay = 0) => {
        ripples.push({ x, y, reach, life, colour, strength, lineWidth, age: -delay });
        if (ripples.length > 24) {
            ripples.shift();
        }
    };

    // ---------- The pointer: the water parts around it ----------

    const pointer = { x: 0, y: 0, vx: 0, vy: 0, active: false, at: 0, rippledAt: 0, bubbledAt: 0 };

    window.addEventListener("pointermove", (event) => {
        const now = performance.now();
        if (pointer.active) {
            const dt = Math.max(8, now - pointer.at) / 1000;
            pointer.vx = (event.clientX - pointer.x) / dt;
            pointer.vy = (event.clientY - pointer.y) / dt;
        }
        pointer.x = event.clientX;
        pointer.y = event.clientY;
        pointer.at = now;
        pointer.active = true;
        const speed = Math.hypot(pointer.vx, pointer.vy);
        if (speed > 280 && now - pointer.rippledAt > 80) {
            pointer.rippledAt = now;
            ripple(pointer.x, pointer.y, 40 + Math.min(40, speed / 40), 900, "200, 225, 255", 0.14, 1.3);
        }
        if (speed > 650 && now - pointer.bubbledAt > 90) {
            pointer.bubbledAt = now;
            bubble(pointer.x + random(-8, 8), pointer.y + random(-8, 8), pointer.vx * 0.15, pointer.vy * 0.15 - 40,
                random(2, 4.5));
        }
    }, { passive: true });

    window.addEventListener("pointerdown", (event) => {
        ripple(event.clientX, event.clientY, 100, 1100, "200, 225, 255", 0.2, 1.6);
        ripple(event.clientX, event.clientY, 64, 900, "200, 225, 255", 0.14, 1.2, 160);
        for (let i = 0; i < 5; i++) {
            bubble(event.clientX + random(-10, 10), event.clientY + random(-6, 6), random(-30, 30),
                random(-140, -60), random(2, 5));
        }
    }, { passive: true });

    const leave = () => {
        pointer.active = false;
    };
    document.documentElement.addEventListener("pointerleave", leave);
    window.addEventListener("blur", leave);

    // ---------- A win: chips drop into the water behind the machine ----------

    window.addEventListener("casino:win", (event) => {
        if (still.matches) {
            return;
        }
        const { left, top, width: w, height: h, power } = event.detail;
        const cx = left + w / 2;
        const cy = top + h / 2;
        if (machine) {
            machine.classList.remove("is-splashing");
            void machine.offsetWidth; // restart the flash of light behind the cabinet
            machine.classList.add("is-splashing");
        }

        // The shock: everything already in the water is pushed back and tips over.
        things.forEach((t) => {
            const dx = t.x - cx;
            const dy = t.y - cy;
            const distance = Math.hypot(dx, dy) || 1;
            const kick = 700 * power * Math.exp(-distance / 520) * t.layer.react;
            t.ovx += (dx / distance) * kick;
            t.ovy += (dy / distance) * kick;
            t.flipRate += random(-6, 6) * power * Math.exp(-distance / 400);
        });
        for (let i = 0; i < (power >= 2 ? 3 : 1); i++) {
            ripple(cx, cy, Math.max(width, height) * (0.35 + 0.2 * power), 1500, "255, 218, 92", 0.3, 3, i * 260);
        }

        // New chips fly out from behind the cabinet, mostly upwards like a splash, then sink.
        const count = Math.round(power * 14);
        for (let i = 0; i < count; i++) {
            const angle = Math.random() < 0.7 ? -Math.PI / 2 + random(-1.35, 1.35) : random(0, Math.PI * 2);
            const out = Math.cos(angle);
            const up = Math.sin(angle);
            const layer = Math.random() < 0.65 ? LAYERS[1] : LAYERS[2];
            const thing = make(layer, cx + out * w * 0.4, cy + up * h * 0.4, Math.random() < 0.55);
            const speed = random(320, 760) * (0.85 + 0.15 * power);
            thing.vx = out * speed;
            thing.vy = up * speed;
            thing.flipRate = random(8, 16) * (Math.random() < 0.5 ? -1 : 1);
            thing.extra = true;
            thing.born = clock + i * 0.001;
            things.push(thing);
        }
        order();
        const extras = things.filter((t) => t.extra && !t.dying).sort((a, b) => a.born - b.born);
        extras.slice(0, Math.max(0, extras.length - MOST_EXTRA)).forEach((t) => {
            t.dying = true;
        });

        // And a rush of bubbles from round its edges.
        for (let i = 0; i < Math.round(power * 26); i++) {
            const angle = random(0, Math.PI * 2);
            const out = Math.cos(angle);
            const up = Math.sin(angle);
            bubble(cx + out * w * random(0.42, 0.52), cy + up * h * random(0.42, 0.52), out * random(60, 220),
                up * random(60, 220) - random(40, 120), random(2, 6));
        }
    });

    // ---------- Drawing ----------

    const drawThing = (t) => {
        const tilt = (t.tumble ? t.turnedOver : t.lean + t.leanSwing * Math.cos(t.rock)) + t.flip;
        const squash = Math.max(0.07, Math.abs(Math.cos(tilt)));
        const lift = Math.sin(tilt) * t.size * 0.09;
        const x = t.x + Math.sin(t.rock) * t.sway + t.ox;
        const y = t.y + t.oy;
        const cos = Math.cos(t.angle);
        const sin = Math.sin(t.angle);
        const a = cos * ratio;
        const b = sin * ratio;
        const c = -sin * squash * ratio;
        const d = cos * squash * ratio;
        const half = t.face.side / 2;
        context.globalAlpha = t.layer.alpha * fadeIn * Math.max(0, t.fading);
        // The side, a little below the face along the tilt, gives the chip its thickness.
        context.setTransform(a, b, c, d, (x - sin * lift) * ratio, (y + cos * lift) * ratio);
        context.drawImage(t.side.art, -half, -half, t.side.side, t.side.side);
        context.setTransform(a, b, c, d, x * ratio, y * ratio);
        context.drawImage(t.face.art, -half, -half, t.face.side, t.face.side);
        if (t.shine) {
            const glint = Math.pow(Math.max(0, Math.cos(tilt - 0.7)), 14);
            if (glint > 0.03) {
                context.globalAlpha *= glint * 0.85;
                context.drawImage(t.shine.art, -half, -half, t.shine.side, t.shine.side);
            }
        }
        context.setTransform(ratio, 0, 0, ratio, 0, 0);
    };

    const drawBubbles = () => {
        const art = bubbleArt();
        for (const b of bubbles) {
            const fade = Math.min(1, b.y / 80);
            if (fade <= 0) {
                continue;
            }
            const x = b.x + Math.sin(b.wobble) * b.r * 0.8;
            context.globalAlpha = fadeIn * fade * 0.9;
            context.drawImage(art.art, x - b.r, b.y - b.r, b.r * 2, b.r * 2);
        }
    };

    const draw = (time) => {
        context.setTransform(1, 0, 0, 1, 0, 0);
        context.globalAlpha = 1;
        context.clearRect(0, 0, canvas.width, canvas.height);
        context.setTransform(ratio, 0, 0, ratio, 0, 0);

        context.fillStyle = "rgb(205, 222, 255)";
        for (const s of specks) {
            context.globalAlpha = s.alpha * fadeIn;
            context.fillRect(s.x, s.y, s.size, s.size);
        }

        // Far chips, then the bubbles, then the near ones in front of them.
        let bubblesDrawn = false;
        for (const t of things) {
            if (!bubblesDrawn && LAYERS.indexOf(t.layer) >= 2) {
                drawBubbles();
                bubblesDrawn = true;
            }
            drawThing(t);
        }
        if (!bubblesDrawn) {
            drawBubbles();
        }

        for (const r of ripples) {
            if (r.age < 0) {
                continue;
            }
            const t = r.age / r.life;
            const eased = 1 - Math.pow(1 - t, 3);
            context.globalAlpha = 1;
            context.strokeStyle = `rgba(${r.colour}, ${r.strength * (1 - t) * (1 - t)})`;
            context.lineWidth = r.lineWidth * (1 - t * 0.6);
            context.beginPath();
            context.arc(r.x, r.y, r.reach * eased, 0, Math.PI * 2);
            context.stroke();
        }
        context.globalAlpha = 1;
    };

    // ---------- Motion ----------

    /** A slow current that carries neighbours along together, so the water moves as one. */
    const current = (x, y, t) => [
        10 * Math.sin(y * 0.0042 + t * 0.19) + 6 * Math.sin((x * 0.6 + y) * 0.0023 - t * 0.12),
        5 * Math.sin(x * 0.0035 + t * 0.15),
    ];

    const stepThings = (dt, time) => {
        const water = 1 - Math.exp(-WATER * dt);
        const pointerSpeed = Math.hypot(pointer.vx, pointer.vy);
        for (const t of things) {
            const [cx, cy] = current(t.x, t.y, time);
            const sinkX = cx * t.layer.current;
            const sinkY = t.layer.fall * t.pace * (0.8 + 0.35 * Math.cos(2 * t.rock)) + cy * t.layer.current;
            t.vx += (sinkX - t.vx) * water;
            t.vy += (sinkY - t.vy) * water;
            t.x += t.vx * dt;
            t.y += t.vy * dt;
            t.rock += t.rockRate * dt;
            t.turnedOver += t.tumble * dt;
            t.angle += t.spin * dt;

            // A flip from a push or a splash slows down and settles face up again.
            const rest = Math.round(t.flip / Math.PI) * Math.PI;
            t.flipRate += (-(t.flip - rest) * 6 - t.flipRate * 1.3) * dt;
            t.flip += t.flipRate * dt;

            let ax = -SPRING * t.ox - DAMPING * t.ovx;
            let ay = -SPRING * t.oy - DAMPING * t.ovy;
            if (pointer.active) {
                const dx = t.x + t.ox - pointer.x;
                const dy = t.y + t.oy - pointer.y;
                const distance = Math.hypot(dx, dy) || 1;
                const reach = REACH * (0.75 + 0.25 * t.layer.react);
                if (distance < reach) {
                    const near = Math.pow(1 - distance / reach, 2) * t.layer.react;
                    ax += (dx / distance) * PUSH * near + (pointer.vx - t.ovx) * DRAG * near;
                    ay += (dy / distance) * PUSH * near + (pointer.vy - t.ovy) * DRAG * near;
                    t.flipRate += near * Math.min(1.5, 0.2 + pointerSpeed / 500) * 30 * dt * Math.sign(dx || 1);
                }
            }
            t.ovx += ax * dt;
            t.ovy += ay * dt;
            t.ox += t.ovx * dt;
            t.oy += t.ovy * dt;
            const off = Math.hypot(t.ox, t.oy);
            if (off > FURTHEST) {
                t.ox *= FURTHEST / off;
                t.oy *= FURTHEST / off;
            }

            if (t.dying) {
                t.fading -= dt / 1.4;
            }

            // Sunk out of sight: a chip from a win is gone; any other starts again from the top.
            const margin = t.size + t.sway + 20;
            if (t.y > height + margin) {
                if (t.extra) {
                    t.fading = 0;
                } else {
                    t.y = -margin - random(0, 80);
                    t.x = random(0, width);
                    t.vx = 0;
                    t.ox = 0;
                    t.oy = 0;
                }
            } else if (t.x < -margin) {
                t.x += width + margin * 2;
            } else if (t.x > width + margin) {
                t.x -= width + margin * 2;
            }
        }
        if (things.some((t) => t.fading <= 0)) {
            things = things.filter((t) => t.fading > 0);
        }
    };

    const stepBubbles = (dt, time) => {
        // A few bubbles always on their way up, about one a second on a laptop screen.
        if (Math.random() < dt * (width * height) / 900000) {
            bubble(random(0, width), height + 10, 0, -random(30, 60), random(1.5, 4.5));
        }
        const water = 1 - Math.exp(-2.4 * dt);
        for (const b of bubbles) {
            b.vx += (current(b.x, b.y, time)[0] * 0.8 - b.vx) * water;
            b.vy += (-(22 + b.r * 9) - b.vy) * water;
            if (pointer.active) {
                const dx = b.x - pointer.x;
                const dy = b.y - pointer.y;
                const distance = Math.hypot(dx, dy) || 1;
                if (distance < REACH) {
                    const near = Math.pow(1 - distance / REACH, 2);
                    b.vx += ((dx / distance) * PUSH * 0.5 + (pointer.vx - b.vx) * DRAG) * near * dt;
                    b.vy += ((dy / distance) * PUSH * 0.5 + (pointer.vy - b.vy) * DRAG) * near * dt;
                }
            }
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.wobble += b.wobbleRate * dt;
        }
        bubbles = bubbles.filter((b) => b.y > -20);
    };

    const stepSpecks = (dt, time) => {
        for (const s of specks) {
            s.x += current(s.x, s.y, time)[0] * 0.4 * dt;
            s.y += s.fall * dt;
            if (s.y > height) {
                s.y = -2;
                s.x = random(0, width);
            }
            if (s.x < 0) {
                s.x += width;
            } else if (s.x > width) {
                s.x -= width;
            }
        }
    };

    const step = (dt, time) => {
        pointer.vx *= Math.exp(-dt * 8);
        pointer.vy *= Math.exp(-dt * 8);
        stepThings(dt, time);
        stepBubbles(dt, time);
        stepSpecks(dt, time);
        for (const r of ripples) {
            r.age += dt * 1000;
        }
        ripples = ripples.filter((r) => r.age < r.life);
    };

    let frame = 0;
    let last = 0;
    let shown = 0;
    const loop = (now) => {
        const dt = Math.min(0.05, (now - last) / 1000 || 0);
        last = now;
        clock += dt;
        fadeIn = Math.min(1, (now - shown) / 1200); // by the wall clock, so a slow first second still fades in
        step(dt, clock);
        draw(clock);
        frame = requestAnimationFrame(loop);
    };

    const start = () => {
        cancelAnimationFrame(frame);
        if (still.matches) {
            fadeIn = 1;
            draw(0);
            return;
        }
        last = performance.now();
        shown = shown || last;
        frame = requestAnimationFrame(loop);
    };

    let resizing = 0;
    window.addEventListener("resize", () => {
        cancelAnimationFrame(resizing);
        resizing = requestAnimationFrame(() => {
            resize();
            if (still.matches) {
                draw(0);
            }
        });
    });
    document.addEventListener("visibilitychange", () => {
        if (document.hidden) {
            cancelAnimationFrame(frame);
        } else {
            start();
        }
    });
    still.addEventListener("change", start);

    resize();
    start();
})();
