// Deep Stack Casino: the tech slot machine and the cashier's price list. Play money only.
(() => {
    "use strict";

    // ---------- Cashier: show prices in the chosen currency ----------

    const cashier = document.querySelector(".cashier-form");
    if (cashier) {
        const showPrices = (code) => {
            cashier.querySelectorAll("[data-currency]").forEach((price) => {
                price.hidden = price.dataset.currency !== code;
            });
        };
        cashier.querySelectorAll("input[name=currency]").forEach((radio) => {
            radio.addEventListener("change", () => showPrices(radio.value));
        });
    }

    // ---------- The machine ----------

    const machine = document.querySelector(".machine");
    const button = document.querySelector(".spin");
    if (!machine || !button) {
        return;
    }
    const reelBox = machine.querySelector(".reels");
    const reels = [...reelBox.querySelectorAll(".reel")];
    const symbols = reelBox.dataset.symbols.split(" ");
    const images = reelBox.dataset.images;
    const verdict = machine.querySelector(".verdict");
    const banner = machine.querySelector(".banner");
    const spinWord = button.querySelector(".spin-word");
    const spinNote = button.querySelector(".spin-note");
    const balanceBox = machine.querySelector(".balance");
    const balance = machine.querySelector(".balance-value");
    const bet = Number(button.dataset.bet);
    const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

    const CONFETTI = ["#FFDA5C", "#FFF8D2", "#E6A417", "#F28C28", "#2F7BEA", "#22C55E", "#F0444F"];

    const chips = (n) => n.toLocaleString("en-US").replace(/,/g, " ");
    const randomSymbol = () => symbols[Math.floor(Math.random() * symbols.length)];
    let shownBalance = Number(balance.textContent.replace(/\D/g, "")) || 0;

    // Load every symbol once up front, so a reel never shows an empty cell while it spins.
    symbols.forEach((id) => {
        const image = new Image();
        image.src = images + id + ".svg";
    });

    /** One symbol on a reel strip: <span class="cell"><img src="symbols/go.svg"></span>. */
    const cell = (id) => {
        const box = document.createElement("span");
        box.className = "cell";
        box.dataset.symbol = id;
        const image = document.createElement("img");
        image.className = "glyph";
        image.src = images + id + ".svg";
        image.alt = "";
        image.draggable = false;
        box.append(image);
        return box;
    };

    const symbolsOn = (reel) => [...reel.querySelectorAll(".cell")].map((c) => c.dataset.symbol);

    // ---------- Reels ----------

    // How a reel moves, in phases. Every reel reaches the same top speed, slow enough to read as a turning drum
    // (about 0.4 symbols a frame), and each phase hands its speed to the next without a jerk.
    const TOP_SPEED = 24 / 1000; // symbols per millisecond
    const WIND_UP = 130; // ms: pulls up a tenth of a symbol before it goes
    const SPEED_UP = 200; // ms: from still to top speed
    const SLOW_DOWN = 600; // ms: from top speed to a stop just past the pay line
    const CRAWL = 1250; // ms: the slow-down for the last reel when the first two match
    const SETTLE = 300; // ms: sinks back onto the pay line
    const LIFT = 0.1; // symbols pulled up at the start
    const OVERSHOOT = 0.09; // symbols run past the pay line
    const STOPS = [1400, 1780, 2160]; // ms: when each reel stops, left to right
    const STAGGER = 70; // ms between the reels starting

    /**
     * Spins one reel onto a symbol. The reel is a strip of symbols that runs downwards: the new strip holds,
     * top to bottom, the final symbol (with a neighbour above it), random symbols, then what's showing now.
     * The strip starts on the current symbol and slides until the final one sits on the pay line.
     *
     * The speed-up ends at top speed (an ease-in whose last slope is 2), the cruise holds it, and the slow-down
     * starts at it (an ease-out whose first slope is 2): so each covers speed × time / 2 and the joins are smooth.
     */
    const spinReel = (reel, finalId, index, crawl) => {
        const strip = reel.querySelector(".strip");
        const [, current, below] = symbolsOn(reel);
        const slowDown = crawl ? CRAWL : SLOW_DOWN;
        const fixed = WIND_UP + SPEED_UP + SETTLE;
        const wanted = Math.max(0, STOPS[index] + (crawl ? CRAWL - SLOW_DOWN : 0) - fixed - slowDown);
        const speedUpDistance = TOP_SPEED * SPEED_UP / 2;
        const slowDownDistance = TOP_SPEED * slowDown / 2;
        // Whole symbols to travel from what's showing to the final one, at least enough for both ramps.
        const travel = Math.max(Math.ceil(speedUpDistance + slowDownDistance),
            Math.round(speedUpDistance + TOP_SPEED * wanted + slowDownDistance - LIFT - OVERSHOOT));
        const cruiseDistance = travel + LIFT + OVERSHOOT - speedUpDistance - slowDownDistance;
        const cruise = cruiseDistance / TOP_SPEED;

        const fillers = Array.from({ length: travel - 1 }, randomSymbol);
        const above = randomSymbol();
        const ids = [above, finalId, ...fillers, current, below];
        strip.replaceChildren(...ids.map(cell));

        const size = strip.firstElementChild.getBoundingClientRect().height;
        const at = (symbolsMoved) => `translateY(${(-(travel + 1) + symbolsMoved) * size}px)`;
        const duration = WIND_UP + SPEED_UP + cruise + slowDown + SETTLE;
        const t1 = WIND_UP / duration;
        const t2 = (WIND_UP + SPEED_UP) / duration;
        const t3 = (WIND_UP + SPEED_UP + cruise) / duration;
        const t4 = (duration - SETTLE) / duration;
        const timing = { duration, delay: index * STAGGER, fill: "both" };

        const move = strip.animate([
            { transform: at(0), offset: 0, easing: "cubic-bezier(.3, 0, .5, 1)" },
            { transform: at(-LIFT), offset: t1, easing: "cubic-bezier(.5, 0, .75, .5)" },
            { transform: at(-LIFT + speedUpDistance), offset: t2, easing: "linear" },
            { transform: at(-LIFT + speedUpDistance + cruiseDistance), offset: t3,
                easing: "cubic-bezier(.25, .5, .35, 1)" },
            { transform: at(travel + OVERSHOOT), offset: t4, easing: "cubic-bezier(.4, 0, .3, 1)" },
            { transform: at(travel), offset: 1 },
        ], timing);
        // A touch of motion blur only while it's at speed.
        const blurEnd = Math.min(t4, t3 + (slowDown * 0.45) / duration);
        strip.animate([
            { filter: "blur(0)", offset: 0 },
            { filter: "blur(0)", offset: t1 },
            { filter: "blur(1.2px)", offset: t2 },
            { filter: "blur(1.2px)", offset: t3 },
            { filter: "blur(0)", offset: blurEnd },
            { filter: "blur(0)", offset: 1 },
        ], { ...timing, fill: "none" });

        return move.finished.then(() => {
            // Keep only what's visible; same symbols in the same place, so nothing moves.
            strip.replaceChildren(...[above, finalId, fillers[0]].map(cell));
            move.cancel();
            land(reel);
        });
    };

    /** A small nod as the reel comes to rest. */
    const land = (reel) => {
        const glyph = reel.querySelector(".cell:nth-child(2) .glyph");
        reel.classList.add("is-landed");
        glyph.addEventListener("animationend", () => reel.classList.remove("is-landed"), { once: true });
    };

    const showReel = (reel, finalId) => {
        reel.querySelector(".strip").replaceChildren(...[randomSymbol(), finalId, randomSymbol()].map(cell));
    };

    /** Which reels are part of a match: all three, or the two that pair up. */
    const matches = ([a, b, c]) => [a === b || a === c, a === b || b === c, a === c || b === c];

    const clearHits = () => reels.forEach((reel) => reel.classList.remove("is-hit", "is-teasing"));

    /** Confetti from the middle of the reels. */
    const burst = (count) => {
        if (reducedMotion.matches) {
            return;
        }
        const layer = document.createElement("div");
        layer.className = "burst";
        layer.setAttribute("aria-hidden", "true");
        machine.append(layer);
        const frame = machine.getBoundingClientRect();
        const middle = reelBox.getBoundingClientRect();
        const x = middle.left - frame.left + middle.width / 2;
        const y = middle.top - frame.top + middle.height / 2;
        let alive = count;
        for (let i = 0; i < count; i++) {
            const bit = document.createElement("i");
            bit.style.left = x + "px";
            bit.style.top = y + "px";
            bit.style.background = CONFETTI[i % CONFETTI.length];
            layer.append(bit);
            const angle = Math.random() * Math.PI * 2;
            const power = 90 + Math.random() * 190;
            const dx = Math.cos(angle) * power * 1.25;
            const dy = Math.sin(angle) * power * 0.7 - 70;
            const turn = (Math.random() - 0.5) * 760;
            const centre = "translate(-50%, -50%) ";
            bit.animate([
                { transform: centre + "scale(.5)", opacity: 1, easing: "cubic-bezier(.1, .7, .3, 1)" },
                { transform: centre + `translate(${dx}px, ${dy}px) rotate(${turn / 2}deg)`, opacity: 1, offset: 0.45,
                    easing: "cubic-bezier(.5, 0, .9, .6)" },
                { transform: centre + `translate(${dx * 1.12}px, ${dy + 170}px) rotate(${turn}deg)`, opacity: 0 },
            ], { duration: 950 + Math.random() * 650, fill: "forwards" }).finished.then(() => {
                alive -= 1;
                if (alive === 0) {
                    layer.remove();
                }
            });
        }
    };

    // ---------- Balance and messages ----------

    let countFrame = 0;
    /** Counts the balance to a new value instead of jumping to it. */
    const countTo = (target, duration) => {
        cancelAnimationFrame(countFrame);
        const from = shownBalance;
        if (reducedMotion.matches || from === target) {
            shownBalance = target;
            balance.textContent = chips(target);
            return;
        }
        const start = performance.now();
        const step = (now) => {
            const t = Math.min(1, (now - start) / duration);
            shownBalance = Math.round(from + (target - from) * (1 - Math.pow(1 - t, 3)));
            balance.textContent = chips(shownBalance);
            if (t < 1) {
                countFrame = requestAnimationFrame(step);
            }
        };
        countFrame = requestAnimationFrame(step);
    };

    /** "+150" (or "+5 free spins") rising out of the balance, and the little chip flips. */
    const floatGain = (text) => {
        if (reducedMotion.matches) {
            return;
        }
        const coin = balanceBox.querySelector(".mini-chip");
        balanceBox.classList.add("is-paying");
        coin.addEventListener("animationend", () => balanceBox.classList.remove("is-paying"), { once: true });
        const gain = document.createElement("span");
        gain.className = "gain";
        gain.setAttribute("aria-hidden", "true");
        gain.textContent = text;
        gain.addEventListener("animationend", () => gain.remove());
        balanceBox.append(gain);
    };

    /** The ribbon over the reels: "Jackpot +1 000", "Big win +150", "5 free spins". */
    const showBanner = (text, free) => {
        if (!banner || reducedMotion.matches) {
            return;
        }
        banner.textContent = text;
        banner.classList.toggle("is-free", free);
        banner.classList.remove("is-showing");
        void banner.offsetWidth; // restart the animation
        banner.classList.add("is-showing");
    };

    /**
     * Tells the water behind the page (floor.js) that chips just dropped in behind the machine: a pair makes a small
     * splash, three of a kind a bigger one, the jackpot the biggest.
     */
    const splash = (power) => {
        const box = machine.getBoundingClientRect();
        window.dispatchEvent(new CustomEvent("casino:win", {
            detail: { left: box.left, top: box.top, width: box.width, height: box.height, power },
        }));
    };

    const say = (message) => {
        verdict.textContent = message;
        verdict.classList.remove("is-new");
        void verdict.offsetWidth; // restart the fade-in
        verdict.classList.add("is-new");
    };

    // ---------- A spin ----------

    const ready = (canSpin, freeSpins) => {
        button.classList.remove("is-busy");
        spinWord.textContent = freeSpins > 0 ? "Free spin" : "Spin";
        spinNote.textContent = freeSpins > 0 ? `${freeSpins} left` : `${bet} chips`;
        machine.classList.toggle("is-free", freeSpins > 0);
        button.disabled = !canSpin;
    };

    button.addEventListener("click", async () => {
        if (button.classList.contains("is-busy")) {
            return;
        }
        button.classList.add("is-busy");
        button.disabled = true;
        machine.classList.remove("is-win", "is-jackpot");
        banner?.classList.remove("is-showing");
        clearHits();
        say("Good luck…");

        let result;
        try {
            const response = await fetch(button.dataset.url, {
                method: "POST",
                headers: { Accept: "application/json" },
                credentials: "same-origin",
            });
            if (!response.ok) {
                throw new Error(String(response.status));
            }
            result = await response.json();
        } catch (error) {
            say("The machine didn't answer. Reload the page and try again.");
            ready(true, 0);
            return;
        }

        if (!result.ok) {
            countTo(result.balance, 300);
            say(result.message);
            ready(false, 0);
            return;
        }

        // The bet leaves the balance when the button is pressed (a free spin takes nothing); the win lands
        // when the reels stop.
        countTo(result.balance - result.win, 350);
        const [first, second] = result.reels;
        const tease = first === second;
        if (reducedMotion.matches) {
            reels.forEach((reel, i) => showReel(reel, result.reels[i]));
        } else {
            const spins = reels.map((reel, i) => spinReel(reel, result.reels[i], i, i === 2 && tease));
            if (tease) {
                // Two down, one to go: the last reel lights up and crawls to its stop.
                spins[1].then(() => reels[2].classList.add("is-teasing"));
            }
            await Promise.all(spins);
            reels[2].classList.remove("is-teasing");
        }
        reelBox.setAttribute("aria-label", "Slot reels: " + result.reels.join(", "));

        if (result.win > 0 || result.freeSpinsWon > 0) {
            matches(result.reels).forEach((hit, i) => reels[i].classList.toggle("is-hit", hit));
        }
        if (result.win > 0) {
            floatGain("+" + chips(result.win));
        } else if (result.freeSpinsWon > 0) {
            floatGain("+" + result.freeSpinsWon + " free spins");
        }
        const big = result.win > 20 || result.freeSpinsWon > 0;
        const jackpot = result.win >= 1000;
        if (result.win > 0 || result.freeSpinsWon > 0) {
            splash(jackpot ? 2 : result.win >= 500 ? 1.5 : big ? 1 : 0.4);
        }
        if (big) {
            machine.classList.add("is-win");
            machine.classList.toggle("is-jackpot", jackpot);
            burst(jackpot ? 48 : 26);
            if (result.freeSpinsWon > 0) {
                showBanner(result.freeSpinsWon + " free spins", true);
            } else {
                showBanner((jackpot ? "Jackpot +" : "Big win +") + chips(result.win), false);
            }
        }
        countTo(result.balance, big ? 1000 : 450);

        const broke = result.balance < bet && result.freeSpins === 0;
        say(broke && result.win === 0
            ? result.message + " That was your last spin: buy more chips at the cashier."
            : result.message);
        ready(!broke, result.freeSpins);
    });
})();
