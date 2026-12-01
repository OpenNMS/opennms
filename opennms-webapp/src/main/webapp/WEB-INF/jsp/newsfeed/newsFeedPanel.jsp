<%--

    Licensed to The OpenNMS Group, Inc (TOG) under one or more
    contributor license agreements.  See the LICENSE.md file
    distributed with this work for additional information
    regarding copyright ownership.

    TOG licenses this file to You under the GNU Affero General
    Public License Version 3 (the "License") or (at your option)
    any later version.  You may not use this file except in
    compliance with the License.  You may obtain a copy of the
    License at:

         https://www.gnu.org/licenses/agpl-3.0.txt

    Unless required by applicable law or agreed to in writing,
    software distributed under the License is distributed on an
    "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
    either express or implied.  See the License for the specific
    language governing permissions and limitations under the
    License.

--%>
<%@page language="java"
        contentType="text/html"
        session="true"
%>

<%@ taglib uri="http://java.sun.com/jsp/jstl/core" prefix="c" %>

<!-- rss/rssNewsPanel.htm -->
<div class="card opennms-newsfeed-wrapper">
    <div class="card-header">
        <a href="https://www.opennms.com/blog/" target="_blank">OpenNMS News Feed</a>
    </div>
    <div id="opennms-newsfeed-content">
    </div>
</div>

<style>
    .opennms-newsfeed-wrapper {
        max-height: 500px;
        overflow: auto;
    }

    #opennms-newsfeed-content {
        padding: 6px 4px 4px 4px;
    }

    .opennms-newsfeed-item {

    }

    .opennms-newsfeed-fallback {
        padding: 4px;
    }
</style>

<script type="text/javascript">
(function() {
    function createTagLink(tag) {
        const url = 'https://www.opennms.com/en/blog/tag/' + tag + '/';
        return '<a href="' + url + '" target="_blank">#' + tag + '</a>';
    }

    function createCategoryLink(category) {
        let cat = category.toLowerCase().replace(' ', '-');

        if (cat === 'on-the-horizon') {
            cat = 'opennms-on-the-horizon';
        }

        const url = 'https://www.opennms.com/en/blog/category/' + cat + '/';
        return '<a href="' + url + '" target="_blank">' + category + '</a>';
    }

    function createTemplate(item, index) {
        const arr = []

        if (index > 0) {
            arr.push('<hr />');
        }

        arr.push('<div class="opennms-newsfeed-item">');
        arr.push('<h6><a href="' + item.link + '" target="_blank">' + item.title + '</a></h6>');
        arr.push('<span>' + item.shortDescription + '</span>');
        arr.push('<br ');

        const categoryLinks = item.categories.map(c => createCategoryLink(c));
        let cats = '<span><strong>&bull;</strong> ' + categoryLinks.join(' ');

        const tagLinks = item.tags.map(t => createTagLink(t));
        const tags = tagLinks.join(' ');

        if (tagLinks.length > 0) {
          cats = cats + ' ' + tags;
        }

        arr.push(cats);
        arr.push('</span>');
        arr.push('</div>');

        return arr.join('\n');
    }

    // Shown whenever the feed has nothing to display, such as on installs without internet access.
    function displayFallback() {
        const template =
          '<div class="opennms-newsfeed-fallback">\n' +
          '<span>Be sure to check <a href="https://www.opennms.com/blog/" target="_blank">opennms.com/blog</a>' +
          ' for the latest news on releases from OpenNMS!</span>\n' +
          '</div>\n';

        $('#opennms-newsfeed-content').empty().append(template);
    }

    function parseNewsFeed(data) {
        if (!data || data.error || !Array.isArray(data.items) || data.items.length === 0) {
            displayFallback();
            return;
        }

        $('#opennms-newsfeed-content').empty();

        data.items.forEach(function(item, index) {
            const template = createTemplate(item, index);
            $('#opennms-newsfeed-content').append(template);
        });
    }

    function getNewsFeed() {
        const newsFeedUrl = 'api/v2/newsfeed';

        $.ajax({
            url: newsFeedUrl,
            method: 'GET',
            dataType: 'json',
            success: function(data) {
                parseNewsFeed(data);
            },
            error: function() {
                displayFallback();
            }
        });
    }

    $(document).ready(function() {
        getNewsFeed();
    });
})();
</script>
