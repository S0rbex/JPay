/*
 * Checkout page: formats the card as it's typed, names the brand, catches typos before the page is sent
 * (the server checks everything again), fills test cards, and stops a second click on "Pay".
 */
(function () {
    var form = document.querySelector('.checkout-form');
    if (!form) {
        return;
    }
    var number = form.querySelector('#cardNumber');
    var expiry = form.querySelector('#expiry');
    var cvc = form.querySelector('#cvc');
    var brand = form.querySelector('#card-brand');
    var pay = form.querySelector('.checkout-pay');

    function digits(value) {
        return value.replace(/\D/g, '');
    }

    function brandOf(value) {
        if (/^4/.test(value)) return 'Visa';
        if (/^(5[1-5]|2(2[2-9]|[3-6]\d|7[01]|720))/.test(value)) return 'Mastercard';
        if (/^3[47]/.test(value)) return 'American Express';
        return '';
    }

    function luhn(value) {
        var sum = 0;
        var double = false;
        for (var i = value.length - 1; i >= 0; i--) {
            var d = +value[i];
            if (double) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            double = !double;
        }
        return value.length >= 12 && value.length <= 19 && sum % 10 === 0;
    }

    function formatNumber() {
        var value = digits(number.value).slice(0, 19);
        var amex = /^3[47]/.test(value);
        var groups = amex ? [4, 6, 5] : [4, 4, 4, 4, 3];
        var parts = [];
        var at = 0;
        groups.forEach(function (size) {
            if (at < value.length) {
                parts.push(value.slice(at, at + size));
                at += size;
            }
        });
        number.value = parts.join(' ');
        brand.textContent = brandOf(value);
    }

    function formatExpiry(event) {
        var value = digits(expiry.value).slice(0, 4);
        if (value.length === 1 && +value > 1) {
            value = '0' + value; // "5" means May
        }
        var deleting = event && event.inputType && event.inputType.indexOf('delete') === 0;
        expiry.value = value.length > 2 || (value.length === 2 && !deleting)
            ? value.slice(0, 2) + ' / ' + value.slice(2)
            : value;
    }

    function showError(input, message) {
        var id = input.id + '-error';
        var error = document.getElementById(id);
        if (!message) {
            input.classList.remove('invalid');
            input.removeAttribute('aria-invalid');
            if (error) error.remove();
            return;
        }
        if (!error) {
            error = document.createElement('span');
            error.className = 'error';
            error.id = id;
            var field = input.closest('fieldset.field') || input.closest('.field');
            field.appendChild(error);
        }
        error.textContent = message;
        input.classList.add('invalid');
        input.setAttribute('aria-invalid', 'true');
        input.setAttribute('aria-describedby', id);
    }

    function problems() {
        var found = [];
        var email = form.querySelector('#email');
        var name = form.querySelector('#holderName');
        var card = digits(number.value);
        var exp = digits(expiry.value);
        var month = +exp.slice(0, 2);
        var year = 2000 + +exp.slice(2, 4);
        var now = new Date();

        found.push([email, !email.value.trim() ? 'Enter your email so the shop can send you a receipt.'
            : !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.value.trim()) ? 'Enter an email like name@example.com.' : '']);
        found.push([number, !card ? 'Enter the card number.'
            : !luhn(card) ? "This card number isn’t valid. Check it and try again." : '']);
        found.push([expiry, exp.length !== 4 || month < 1 || month > 12
            ? 'Enter the expiry date as month / year, like 08 / 28.'
            : year < now.getFullYear() || (year === now.getFullYear() && month < now.getMonth() + 1)
                ? 'This card has expired.' : '']);
        found.push([cvc, !/^\d{3,4}$/.test(cvc.value) ? 'The security code is 3 or 4 digits.' : '']);
        found.push([name, !name.value.trim() ? "Enter the name as it’s printed on the card." : '']);
        return found;
    }

    number.addEventListener('input', formatNumber);
    expiry.addEventListener('input', formatExpiry);
    cvc.addEventListener('input', function () {
        cvc.value = digits(cvc.value).slice(0, 4);
    });

    // Tell about a mistake when the buyer leaves a field, not while they type.
    [number, expiry, cvc].forEach(function (input) {
        input.addEventListener('blur', function () {
            if (!input.value) return;
            problems().forEach(function (pair) {
                if (pair[0] === input) showError(input, pair[1]);
            });
        });
    });

    form.addEventListener('submit', function (event) {
        var first = null;
        problems().forEach(function (pair) {
            showError(pair[0], pair[1]);
            if (pair[1] && !first) first = pair[0];
        });
        if (first) {
            event.preventDefault();
            first.focus();
            return;
        }
        pay.disabled = true;
        pay.textContent = pay.dataset.busyLabel;
    });

    // Test mode: one click fills a working card, so a demo takes seconds.
    document.querySelectorAll('.test-card').forEach(function (button) {
        button.addEventListener('click', function () {
            var email = form.querySelector('#email');
            var name = form.querySelector('#holderName');
            number.value = button.dataset.number;
            formatNumber();
            expiry.value = '12 / ' + String((new Date().getFullYear() + 3) % 100).padStart(2, '0');
            cvc.value = '123';
            if (!email.value) email.value = 'buyer@example.com';
            if (!name.value) name.value = 'Test Buyer';
            [email, number, expiry, cvc, name].forEach(function (input) {
                showError(input, '');
            });
            pay.focus();
        });
    });

    if (number.value) formatNumber();
})();
