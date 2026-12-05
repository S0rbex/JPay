/*
 * New payment form: answers "where will this payment go?" before it is sent.
 * Each merchant card carries data-route="Stripe=EUR USD;LiqPay=UAH USD" (providers in priority order)
 * and data-default-currency. Picking a merchant selects its usual currency; picking a currency shows
 * which provider JPay will use, the same rule the server applies. The server still validates on submit.
 */
(function () {
    var form = document.querySelector('.payment-form');
    if (!form) {
        return;
    }
    var merchants = form.querySelectorAll('input[name="merchantId"]');
    var currencies = form.querySelectorAll('input[name="currency"]');
    var suffix = form.querySelector('#amount-code');
    var preview = form.querySelector('.route-preview');
    var path = preview.querySelector('.route-preview-path');
    var text = preview.querySelector('.route-preview-text');

    function checked(inputs) {
        for (var i = 0; i < inputs.length; i++) {
            if (inputs[i].checked) {
                return inputs[i];
            }
        }
        return null;
    }

    function routeOf(merchantInput) {
        var data = merchantInput.closest('[data-route]').dataset.route || '';
        return data.split(';').filter(Boolean).map(function (part) {
            var pair = part.split('=');
            return { name: pair[0], currencies: (pair[1] || '').split(' ').filter(Boolean) };
        });
    }

    function chip(name, state) {
        var span = document.createElement('span');
        span.className = 'route-chip is-' + state;
        span.textContent = name;
        return span;
    }

    function update() {
        var merchant = checked(merchants);
        var currency = checked(currencies);
        var code = currency ? currency.value : '';
        if (suffix && code) {
            suffix.textContent = code;
        }

        // Under each currency: this merchant's providers that accept it, or a clear "no".
        var route = merchant ? routeOf(merchant) : null;
        currencies.forEach(function (input) {
            var card = input.closest('.currency-option');
            var line = card.querySelector('.currency-option-providers');
            if (!card.dataset.allProviders) {
                card.dataset.allProviders = line.textContent;
            }
            if (!route) {
                line.textContent = card.dataset.allProviders;
                card.classList.remove('is-unavailable');
                return;
            }
            var names = route.filter(function (p) {
                return p.currencies.indexOf(input.value) !== -1;
            }).map(function (p) {
                return p.name;
            });
            line.textContent = names.length ? names.join(', ') : 'No provider';
            card.classList.toggle('is-unavailable', names.length === 0);
        });

        path.textContent = '';
        if (!merchant || !code) {
            preview.hidden = true;
            return;
        }
        preview.hidden = false;
        preview.classList.remove('is-blocked');

        var chosen = null;
        var skipped = [];
        route.forEach(function (provider) {
            var accepts = provider.currencies.indexOf(code) !== -1;
            var state = chosen ? 'spare' : accepts ? 'chosen' : 'skipped';
            if (state === 'chosen') {
                chosen = provider.name;
            } else if (state === 'skipped') {
                skipped.push(provider.name);
            }
            path.appendChild(chip(provider.name, state));
        });

        if (chosen) {
            text.textContent = 'Goes to ' + chosen + '.' + (skipped.length
                ? ' ' + skipped.join(' and ') + (skipped.length === 1 ? " doesn't" : " don't") + ' accept ' + code + '.'
                : '');
        } else {
            preview.classList.add('is-blocked');
            text.textContent = route.length
                ? "None of this merchant's providers accept " + code + '. Pick another currency.'
                : 'This merchant has no providers yet, so JPay has nowhere to send the payment.';
        }
    }

    merchants.forEach(function (input) {
        input.addEventListener('change', function () {
            // A new merchant starts from its usual currency.
            var preferred = input.closest('[data-default-currency]').dataset.defaultCurrency;
            currencies.forEach(function (c) {
                if (c.value === preferred) {
                    c.checked = true;
                }
            });
            update();
        });
    });
    currencies.forEach(function (input) {
        input.addEventListener('change', update);
    });
    update();
})();
