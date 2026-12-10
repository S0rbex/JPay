/*
 * Upload forms (data-busy="…"): a file over the size limit is caught before it's sent, and while the server
 * works the button shows the data-busy text, since reading a document can take a few seconds.
 */
(function () {
    document.querySelectorAll('form[data-busy]').forEach(function (form) {
        var input = form.querySelector('input[type=file][data-max-bytes]');
        if (input) {
            input.addEventListener('change', function () {
                var file = input.files[0];
                var tooLarge = file && file.size > Number(input.dataset.maxBytes);
                input.setCustomValidity(tooLarge ? input.dataset.tooLarge : '');
                if (tooLarge) {
                    input.reportValidity();
                }
            });
        }
        form.addEventListener('submit', function () {
            var button = form.querySelector('button[type=submit]');
            button.disabled = true;
            button.textContent = form.dataset.busy;
        });
    });
})();
