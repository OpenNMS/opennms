<template>
  <div class="help-section" data-test="about-applications">
    <div class="section-title">Service groups</div>
    <p>A service group collects monitored services that together deliver one thing your users rely on, such as a web store made of web, database and DNS services.</p>
    <div class="section-title">Services</div>
    <p>Any monitored service on any node can belong to one or more service groups. Adding a service here does not change how the core server polls it.</p>
  </div>
  <div class="help-section" data-test="about-perspectives">
    <div class="section-title">Perspective locations</div>
    <p>The perspective poller checks the service group's services from each of these monitoring locations, so you see outages the way users in those places would. The Default location is the core server itself. Without perspective locations the service group is only a grouping.</p>
    <div class="section-title">Delete</div>
    <p>Removes the service group only. Its services, their nodes and their outage history stay. A service that no other service group checks from the same location stops being checked from there, and its open perspective outage is closed.</p>
  </div>
</template>
