// Vyshnia Casino: the slot machine and the cashier's price list. Play money only.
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
    const SVG_NS = "http://www.w3.org/2000/svg";
    const reelBox = machine.querySelector(".reels");
    const reels = [...reelBox.querySelectorAll(".reel")];
    const symbols = reelBox.dataset.symbols.split(" ");
    const sprite = reelBox.dataset.sprite;
    const verdict = machine.querySelector(".verdict");
    const balanceBox = machine.querySelector(".balance");
    const balance = machine.querySelector(".balance-value");
    const bet = Number(button.dataset.bet);
    const csrfToken = document.querySelector("meta[name=_csrf]")?.content;
    const csrfHeader = document.querySelector("meta[name=_csrf_header]")?.content;
    const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

    const chips = (n) => n.toLocaleString("en-US").replace(/,/g, " ");
    const randomSymbol = () => symbols[Math.floor(Math.random() * symbols.length)];
    let shownBalance = Number(balance.textContent.replace(/\D/g, "")) || 0;

    /** One symbol on a reel strip: <span class="cell"><svg><use href="symbols.svg#cherry"></svg></span>. */
    const cell = (id) => {
        const box = document.createElement("span");
        box.className = "cell";
        box.dataset.symbol = id;
        const svg = document.createElementNS(SVG_NS, "svg");
        svg.setAttribute("class", "glyph");
        svg.setAttribute("viewBox", "0 0 64 64");
        svg.setAttribute("aria-hidden", "true");
        svg.setAttribute("focusable", "false");
        const use = document.createElementNS(SVG_NS, "use");
        use.setAttribute("href", sprite + "#" + id);
        svg.append(use);
        box.append(svg);
        return box;
    };

    const symbolsOn = (reel) => [...reel.querySelectorAll(".cell")].map((c) => c.dataset.symbol);

    // ---------- Reels ----------

    const WIND_UP = 160; // ms: the reel pulls back a little before it goes
    const SETTLE = 280; // ms: it runs a touch past the pay line and eases back onto it

    /**
     * Spins one reel onto a symbol. The reel is a strip of symbols that runs downwards: the new strip holds,
     * top to bottom, the final symbol (with a neighbour above it), random symbols, then what's showing now.
     * The strip starts on the current symbol and slides until the final one sits on the pay line.
     */
    const spinReel = (reel, finalId, index) => {
        const strip = reel.querySelector(".strip");
        const [, current, below] = symbolsOn(reel);
        const fillers = Array.from({ length: 14 + index * 6 }, randomSymbol);
        const above = randomSymbol();
        const ids = [above, finalId, ...fillers, current, below];
        strip.replaceChildren(...ids.map(cell));

        const size = strip.firstElementChild.getBoundingClientRect().height;
        const from = -(ids.length - 2) * size;
        const to = -size;
        const duration = 1300 + index * 450;
        const windUpEnd = WIND_UP / duration;
        const settleStart = 1 - SETTLE / duration;

        const move = strip.animate([
            { transform: `translateY(${from}px)`, easing: "cubic-bezier(.4, 0, .6, 1)" },
            { transform: `translateY(${from - size * 0.16}px)`, offset: windUpEnd, easing: "cubic-bezier(.32, 0, .12, 1)" },
            { transform: `translateY(${to + size * 0.14}px)`, offset: settleStart, easing: "cubic-bezier(.45, 0, .3, 1)" },
            { transform: `translateY(${to}px)` },
        ], { duration, fill: "forwards" });
        // A little motion blur while it's fast.
        strip.animate([
            { filter: "blur(0)" },
            { filter: "blur(1.2px)", offset: windUpEnd + 0.1 },
            { filter: "blur(1.2px)", offset: settleStart - 0.3 },
            { filter: "blur(0)", offset: settleStart },
            { filter: "blur(0)" },
        ], { duration });

        return move.finished.then(() => {
            // Keep only what's visible; same symbols in the same place, so nothing moves.
            strip.replaceChildren(...[above, finalId, fillers[0]].map(cell));
            strip.style.transform = "";
            move.cancel();
        });
    };

    const showReel = (reel, finalId) => {
        reel.querySelector(".strip").replaceChildren(...[randomSymbol(), finalId, randomSymbol()].map(cell));
    };

    /** Which reels are part of a match: all three, or the two that pair up. */
    const matches = ([a, b, c]) => [a === b || a === c, a === b || b === c, a === c || b === c];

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

    const floatGain = (win) => {
        if (reducedMotion.matches) {
            return;
        }
        const gain = document.createElement("span");
        gain.className = "gain";
        gain.setAttribute("aria-hidden", "true");
        gain.textContent = "+" + chips(win);
        gain.addEventListener("animationend", () => gain.remove());
        balanceBox.append(gain);
    };

    const say = (message) => {
        verdict.textContent = message;
        verdict.classList.remove("is-new");
        void verdict.offsetWidth; // restart the fade-in
        verdict.classList.add("is-new");
    };

    // ---------- A spin ----------

    const ready = (canSpin) => {
        button.classList.remove("is-busy");
        button.disabled = !canSpin;
    };

    button.addEventListener("click", async () => {
        if (button.classList.contains("is-busy")) {
            return;
        }
        button.classList.add("is-busy");
        button.disabled = true;
        machine.classList.remove("is-win", "is-jackpot");
        reels.forEach((reel) => reel.classList.remove("is-hit"));
        say("Good luck…");

        let result;
        try {
            const headers = { Accept: "application/json" };
            if (csrfToken && csrfHeader) {
                headers[csrfHeader] = csrfToken;
            }
            const response = await fetch(button.dataset.url, {
                method: "POST",
                headers,
                credentials: "same-origin",
            });
            if (!response.ok) {
                throw new Error(String(response.status));
            }
            result = await response.json();
        } catch (error) {
            say("The machine didn't answer. Reload the page and try again.");
            ready(true);
            return;
        }

        if (!result.ok) {
            countTo(result.balance, 300);
            say(result.message);
            ready(false);
            return;
        }

        // The bet leaves the balance when the lever is pulled; the win lands when the reels stop.
        countTo(result.balance - result.win, 350);
        if (reducedMotion.matches) {
            reels.forEach((reel, i) => showReel(reel, result.reels[i]));
        } else {
            await Promise.all(reels.map((reel, i) => spinReel(reel, result.reels[i], i)));
        }
        reelBox.setAttribute("aria-label", "Slot reels: " + result.reels.join(", "));

        if (result.win > 0) {
            matches(result.reels).forEach((hit, i) => reels[i].classList.toggle("is-hit", hit));
            floatGain(result.win);
        }
        if (result.win > bet) {
            machine.classList.add("is-win");
            machine.classList.toggle("is-jackpot", result.win >= 500);
        }
        countTo(result.balance, result.win > bet ? 1000 : 450);

        const broke = result.balance < bet;
        say(broke && result.win === 0
            ? result.message + " That was your last spin: buy more chips at the cashier."
            : result.message);
        ready(!broke);
    });
})();
