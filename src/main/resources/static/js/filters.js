/* Selects marked data-autosubmit apply as soon as they change; their "Show" button is only for no-JS. */
(function () {
    document.querySelectorAll('select[data-autosubmit]').forEach(function (select) {
        var button = select.form.querySelector('.js-hide');
        if (button) button.hidden = true;
        select.addEventListener('change', function () {
            select.form.submit();
        });
    });
})();
