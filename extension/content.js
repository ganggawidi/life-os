(() => {
  function isVisible(el) {
    if (!el) return false;
    const style = window.getComputedStyle(el);
    if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
      return false;
    }
    const rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }

  function setNativeValue(el, value) {
    const proto = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value");
    if (proto && proto.set) {
      proto.set.call(el, value);
    } else {
      el.value = value;
    }
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
    el.dispatchEvent(new KeyboardEvent("keyup", { bubbles: true }));
  }

  function findLoginInputs() {
    const inputs = Array.from(document.querySelectorAll("input")).filter(
      (el) => !el.disabled && !el.readOnly && isVisible(el)
    );

    const passwordInput =
      inputs.find((el) => (el.type || "").toLowerCase() === "password") ||
      inputs.find((el) => /pass|sandi/i.test(`${el.name} ${el.id} ${el.autocomplete}`));

    const userRegex = /email|user|login|akun|account|identifier|phone|tel|uid/i;
    let usernameInput = inputs.find((el) => {
      if (el === passwordInput) return false;
      const t = (el.type || "text").toLowerCase();
      if (!["text", "email", "tel", ""].includes(t)) return false;
      if (t === "email") return true;
      const meta = `${el.name} ${el.id} ${el.placeholder} ${el.autocomplete} ${el.getAttribute("aria-label") || ""}`;
      return userRegex.test(meta);
    });

    if (!usernameInput && passwordInput) {
      const pwdIdx = inputs.indexOf(passwordInput);
      for (let i = pwdIdx - 1; i >= 0; i--) {
        const cand = inputs[i];
        const t = (cand.type || "text").toLowerCase();
        if (["text", "email", "tel", ""].includes(t)) {
          usernameInput = cand;
          break;
        }
      }
    }

    return { usernameInput, passwordInput };
  }

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (msg?.type === "LIFEOS_AUTOFILL") {
      const { usernameInput, passwordInput } = findLoginInputs();
      let filledCount = 0;
      if (usernameInput && msg.username) {
        usernameInput.focus();
        setNativeValue(usernameInput, msg.username);
        filledCount++;
      }
      if (passwordInput && msg.password) {
        passwordInput.focus();
        setNativeValue(passwordInput, msg.password);
        filledCount++;
      }
      sendResponse({ ok: filledCount > 0, filledCount });
    }
  });
})();
