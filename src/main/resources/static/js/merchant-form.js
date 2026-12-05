// Merchant form: when the default currency changes, mark provider cards that don't accept it.
// Purely a hint — the form works the same without JavaScript.
(function () {
    const radios = document.querySelectorAll('input[name="defaultCurrency"]');
    const cards = document.querySelectorAll('.option-provider[data-currencies]');
    if (radios.length === 0 || cards.length === 0) {
        return;
    }

    function update() {
        const checked = document.querySelector('input[name="defaultCurrency"]:checked');
        const currency = checked ? checked.value : null;
        cards.forEach(function (card) {
            const accepted = card.dataset.currencies.split(',').filter(Boolean);
            const mismatch = currency !== null && accepted.length > 0 && !accepted.includes(currency);
            card.classList.toggle('is-mismatch', mismatch);
            const note = card.querySelector('.option-mismatch');
            if (note) {
                note.textContent = mismatch ? "Doesn't accept " + currency : '';
            }
        });
    }

    radios.forEach(function (radio) {
        radio.addEventListener('change', update);
    });
    update();
})();
