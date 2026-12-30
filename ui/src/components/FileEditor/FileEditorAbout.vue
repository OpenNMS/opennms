<template>
  <div class="help-section">
    <div class="section-title">What the file editor is for</div>
    <p>
      This is the file system editor. Here you can view and manage your files.
    </p>
    <p>
      You must have the <code>ROLE_FILESYSTEM_EDITOR</code> role to access the file system editor.
    </p>
  </div>
  <div class="help-section">
    <div class="section-title">How to use this page</div>
    <p>
      <strong>Show modified files only</strong> toggles whether modified or non-modified files
      are displayed. To count as "modified", the file must exist in the OpenNMS
      <code>etc-pristine</code> folder (usually under <code>share</code>), and differ from the
      pristine version.
    </p>
    <p>
      Use the <strong>Save</strong> button to save changes to the selected file. Use the
      <strong>Reset</strong> button to discard changes and revert the file to its previous state.
    </p>
  </div>
</template>

<script setup lang="ts">
</script>
