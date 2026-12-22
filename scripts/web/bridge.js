// GENESIS's side of the page: small synchronous calls for evaluateJavascript, over page-agent's PageController.
// Slow work (a click, typing) is started with run() and its result is collected with poll().
var MAX_LABEL = 90;
var pc = new PageController({ viewportExpansion: 250 });
var jobs = {};
var nextJob = 1;

function clean(s) { return (s || "").replace(/\s+/g, " ").trim(); }

function labelOf(el) {
	var byId = el.id && document.querySelector('label[for="' + CSS.escape(el.id) + '"]');
	var own = el.tagName === "INPUT" && /^(submit|button|reset)$/i.test(el.type) ? el.value : "";
	return clean(el.getAttribute("aria-label") || own || el.innerText || (byId && byId.innerText) || (el.closest("label") || {}).innerText ||
		el.placeholder || el.title || el.alt || (el.querySelector && (el.querySelector("img[alt]") || {}).alt) || el.name || "").slice(0, MAX_LABEL);
}

function isSubmit(el) {
	return !!el.form && ((el.tagName === "BUTTON" && (el.type || "submit") === "submit") || (el.tagName === "INPUT" && /^(submit|image)$/i.test(el.type)));
}

/** The words on the button that a form sends with, so pressing enter is judged like pressing that button. */
function submitLabel(el) {
	if (!el.form) return "";
	var b = Array.prototype.find.call(el.form.elements, isSubmit);
	return b ? labelOf(b) : "";
}

/** The form carries something written for others or about the person (a message, an email, a phone), not a search. */
function sendsForm(el) {
	var f = el.form;
	if (!f || (f.method || "get").toLowerCase() !== "post") return false;
	return Array.prototype.some.call(f.elements, function (e) {
		return e.tagName === "TEXTAREA" || /^(email|tel|password|file)$/i.test(e.type || "");
	});
}

function describe(node) {
	var el = node.ref;
	var tag = el.tagName.toLowerCase();
	var type = (el.type || "").toLowerCase();
	return {
		label: labelOf(el), tag: tag, type: tag === "input" || tag === "button" ? type : "",
		href: tag === "a" ? el.href || "" : "",
		editable: tag === "textarea" || !!el.isContentEditable || (tag === "input" && !/^(submit|button|reset|image|checkbox|radio|file|range|color|hidden)$/.test(type)),
		password: tag === "input" && (type === "password" || /one-time-code|cc-/.test(el.autocomplete || "")),
		submit: isSubmit(el), form: submitLabel(el), sends: sendsForm(el),
		value: tag === "input" && type === "password" ? "" : clean(String(el.isContentEditable ? el.innerText : el.value || "")).slice(0, 200),
	};
}

window.__genesisPage = {
	/** Starts reading the page; poll() gives the page as numbered elements. */
	read: function () {
		return start(pc.getBrowserState().then(function (s) {
			var els = {};
			pc.selectorMap.forEach(function (node, i) { els[i] = describe(node); });
			return { url: s.url, title: s.title, content: s.content, elements: els,
				above: Math.round(window.scrollY), below: Math.max(0, Math.round(document.documentElement.scrollHeight - window.innerHeight - window.scrollY)) };
		}));
	},
	click: function (i) { return start(pc.clickElement(i)); },
	type: function (i, text) { return start(pc.inputText(i, text)); },
	select: function (i, option) { return start(pc.selectOption(i, option)); },
	scroll: function (down, i) { return start(pc.scroll({ down: down, numPages: 0.8, index: i === null ? undefined : i })); },
	/** Enter in field i: the page's own key handler first, then the form. */
	enter: function (i) {
		var node = pc.selectorMap.get(i);
		if (!node) return start(Promise.resolve({ success: false, message: "no element" }));
		var el = node.ref;
		el.focus();
		var opts = { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true, cancelable: true };
		var go = el.dispatchEvent(new KeyboardEvent("keydown", opts));
		if (go) el.dispatchEvent(new KeyboardEvent("keypress", opts));
		el.dispatchEvent(new KeyboardEvent("keyup", opts));
		if (go && el.form && el.tagName !== "TEXTAREA") el.form.requestSubmit ? el.form.requestSubmit() : el.form.submit();
		return start(new Promise(function (ok) { setTimeout(function () { ok({ success: true, message: "enter" }); }, 200); }));
	},
	/** All the words on the page, without scrolling. */
	text: function () { return (document.body ? document.body.innerText : "").replace(/[ \t]+/g, " ").replace(/\n\s*\n+/g, "\n").slice(0, 60000); },
	/** Takes GENESIS's numbers off the page while the person uses it. */
	clear: function () { pc.cleanUpHighlights(); },
	/** null while the job runs; then its result, once. */
	poll: function (id) {
		var r = jobs[id];
		if (r === undefined || r === null) return null;
		delete jobs[id];
		return r;
	},
};

function start(promise) {
	var id = nextJob++;
	jobs[id] = null;
	promise.then(function (r) { jobs[id] = { ok: true, value: r }; }, function (e) { jobs[id] = { ok: false, error: String(e) }; });
	return id;
}
