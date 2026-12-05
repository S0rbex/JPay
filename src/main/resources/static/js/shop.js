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
    const reels = [...machine.querySelectorAll(".reel")];
    const symbols = machine.querySelector(".reels").dataset.symbols.split(" ");
    const verdict = machine.querySelector(".verdict");
    const balance = machine.querySelector(".balance-value");
    const bet = Number(button.dataset.bet);
    const csrfToken = document.querySelector("meta[name=_csrf]")?.content;
    const csrfHeader = document.querySelector("meta[name=_csrf_header]")?.content;
    const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

    const chips = (n) => n.toLocaleString("en-US").replace(/,/g, " ");
    const randomSymbol = () => symbols[Math.floor(Math.random() * symbols.length)];
    const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

    // Each reel flicks through random symbols until it's told what to stop on.
    const startReel = (reel) => {
        reel.classList.remove("is-stopped");
        reel.classList.add("is-spinning");
        const timer = setInterval(() => {
            reel.textContent = randomSymbol();
        }, 70);
        return (symbol) => {
            clearInterval(timer);
            reel.classList.remove("is-spinning");
            reel.textContent = symbol;
            void reel.offsetWidth; // restart the settle animation
            reel.classList.add("is-stopped");
        };
    };

    const stopAll = async (stoppers, result) => {
        for (let i = 0; i < stoppers.length; i++) {
            if (stoppers.length > 1) {
                await wait(i === 0 ? 550 : 320);
            }
            stoppers[i](result[i]);
        }
    };

    button.addEventListener("click", async () => {
        button.disabled = true;
        machine.classList.remove("is-win", "is-jackpot");
        verdict.textContent = "Spinning…";

        const animate = !reducedMotion.matches;
        const stoppers = animate ? reels.map(startReel) : [];
        const shown = reels.map((reel) => reel.textContent);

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
            stoppers.forEach((stop, i) => stop(shown[i]));
            verdict.textContent = "The machine didn't answer. Reload the page and try again.";
            button.disabled = false;
            return;
        }

        if (!result.ok) {
            stoppers.forEach((stop, i) => stop(shown[i]));
            balance.textContent = chips(result.balance);
            verdict.textContent = result.message;
            return;
        }

        // The bet leaves the balance as soon as the lever is pulled; the win lands when the reels stop.
        balance.textContent = chips(result.balance - result.win);
        if (animate) {
            await stopAll(stoppers, result.reels);
        } else {
            reels.forEach((reel, i) => {
                reel.textContent = result.reels[i];
            });
        }

        balance.textContent = chips(result.balance);
        if (result.win > bet) {
            machine.classList.add("is-win");
            machine.classList.toggle("is-jackpot", result.win >= 500);
        }
        const broke = result.balance < bet;
        verdict.textContent = broke && result.win === 0
            ? result.message + " That was your last spin: buy more chips at the cashier."
            : result.message;
        button.disabled = broke;
    });
})();
