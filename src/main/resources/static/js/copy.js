/*
 * Buttons with data-copy="…" copy that text and say "Copied" for a moment.
 * Forms with data-confirm="…" ask that question before they are sent (for actions that can't be undone).
 * A submit button can carry its own data-confirm, for forms with one button per answer.
 */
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

(function () {
    document.addEventListener('submit', function (event) {
        var button = event.submitter;
        var question = (button && button.dataset && button.dataset.confirm)
            || (event.target.dataset && event.target.dataset.confirm);
        if (question && !window.confirm(question)) {
            event.preventDefault();
        }
    });
})();
