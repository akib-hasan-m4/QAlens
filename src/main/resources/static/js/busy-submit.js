// Forms with data-busy take a while: show the message on the button and block a second submit.
(function () {
    document.addEventListener('submit', function (event) {
        var text = event.target.getAttribute('data-busy');
        var button = text && event.target.querySelector('button[type=submit]');
        if (button) {
            button.dataset.label = button.textContent;
            button.textContent = text;
            button.disabled = true;
        }
    });
    // the Back button can restore the page as it was left, with the button still disabled
    window.addEventListener('pageshow', function (event) {
        if (event.persisted) {
            document.querySelectorAll('form[data-busy] button[data-label]').forEach(function (button) {
                button.textContent = button.dataset.label;
                button.disabled = false;
            });
        }
    });
})();
