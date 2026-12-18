# Typed actions: apps and notifications


- launchApp requires component, a flattened Android component. Check activityLaunches. Accepted launch is not foreground verification.
- appAction requires component and action: launch, appInfo, uninstall or forceStop. Typed actions refuse addShortcut. Force stop needs approved root.
- postNotification requires title and text within configured title/text limits. Android posting access applies.
- explicitIntent requires intentType activity/broadcast and component; optional action. This typed form has no data URI. Use the ordinary intent command for its broader schema.
- notificationControl requires an unexpired plain actionToken from notificationsList. Use ordinary notificationManage for inline reply, dismiss or snooze.

~~~json
~~~


None of these actions silently grants Android access. Message submission is not delivery, notification invocation is not remote application success, and a dispatch array is not transactional. Only perform external effects the owner requested.

