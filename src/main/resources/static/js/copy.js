/* Buttons with data-copy="…" copy that text and say "Copied" for a moment. */
(function () {
    document.addEventListener('click', function (event) {
        var button = event.target.closest('[data-copy]');
        if (!button || !navigator.clipboard) {
            return;
        }
        var label = button.dataset.label || button.textContent;
        button.dataset.label = label;
        navigator.clipboard.writeText(button.dataset.copy).then(function () {
            button.textContent = 'Copied';
            clearTimeout(button._copyTimer);
            button._copyTimer = setTimeout(function () {
                button.textContent = label;
            }, 1600);
        });
    });
})();
