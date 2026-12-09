browser.runtime.onMessage.addListener((message, sender) => {
  if (!message || message.type !== "ibrahim:get-scripts") return undefined;
  return browser.runtime.sendNativeMessage("browser", {
    type: "ibrahim:get-scripts",
    url: String(message.url || sender.url || "")
  });
});
