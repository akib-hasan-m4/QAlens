// New-defect form (M11): "Use" copies a triage suggestion into its field; "Mark as duplicate" sets the defect this
// one duplicates, which the server checks again when the form is filed.
(function () {
    function byId(id) {
        return document.getElementById(id);
    }

    function flash(el) {
        el.classList.add('used');
        setTimeout(function () { el.classList.remove('used'); }, 1200);
    }

    function setDuplicate(id, label) {
        byId('duplicateOfId').value = id || '';
        byId('dup-choice').hidden = !id;
        byId('dup-choice-label').textContent = label || '';
        byId('file-defect').textContent = id ? 'File as duplicate' : 'File defect';
    }

    document.addEventListener('click', function (event) {
        var use = event.target.closest('[data-use-field]');
        if (use) {
            var field = byId(use.getAttribute('data-use-field'));
            if (field) {
                field.value = use.getAttribute('data-use-value');
                flash(field);
            }
            return;
        }
        var mark = event.target.closest('[data-mark-duplicate]');
        if (mark) {
            setDuplicate(mark.getAttribute('data-mark-duplicate'), mark.getAttribute('data-label'));
            return;
        }
        if (event.target.closest('#dup-undo')) {
            setDuplicate(null, null);
        }
    });
})();
