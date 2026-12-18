<template>
  <div class="help-section">
    <div class="section-title">Event Notifications</div>
    <p>
      An event notification says which events send a notification and what it says. It matches
      an event by its UEI, and can narrow the match with a filter rule, services and event
      parameters (varbinds). It names the destination path that sends it, and holds the subject
      and the message text. Each notification can be turned on or off on its own.
    </p>
  </div>
  <div class="help-section">
    <div class="section-title">Destination Paths</div>
    <p>
      A destination path says who receives a notification, and how. Its targets are users,
      groups, on-call roles or email addresses, each with the methods used to reach them, such
      as email. The initial delay waits before the first message. An escalation sends to more
      targets when the notification has not been acknowledged after the given time.
    </p>
  </div>
  <div class="help-section">
    <div class="section-title">Path Outages and General</div>
    <p>
      <strong>Path Outages</strong> set a critical path for a group of nodes, so that their
      node-down notifications are not sent while the critical path itself is down.
      <strong>General</strong> turns all notifications on or off for the whole system.
    </p>
  </div>
</template>

<script setup lang="ts">
</script>
