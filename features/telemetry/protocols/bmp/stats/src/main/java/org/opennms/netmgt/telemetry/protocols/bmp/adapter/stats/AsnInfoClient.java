/*
 * Licensed to The OpenNMS Group, Inc (TOG) under one or more
 * contributor license agreements.  See the LICENSE.md file
 * distributed with this work for additional information
 * regarding copyright ownership.
 *
 * TOG licenses this file to You under the GNU Affero General
 * Public License Version 3 (the "License") or (at your option)
 * any later version.  You may not use this file except in
 * compliance with the License.  You may obtain a copy of the
 * License at:
 *
 *      https://www.gnu.org/licenses/agpl-3.0.txt
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied.  See the License for the specific
 * language governing permissions and limitations under the
 * License.
 */
package org.opennms.netmgt.telemetry.protocols.bmp.adapter.stats;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import org.opennms.netmgt.dao.api.SessionUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpAsnInfo;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpAsnInfoDao;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import com.google.common.util.concurrent.ThreadFactoryBuilder;

public class AsnInfoClient {

    private static final Logger LOG = LoggerFactory.getLogger(AsnInfoClient.class);

    private static final Integer DEFAULT_HOUR_OF_THE_DAY = 2;

    private static final int MAX_LOOKUPS_PER_RUN = 5000;

    private final ThreadFactory threadFactory = new ThreadFactoryBuilder()
            .setNameFormat("UpdateAsnInfo-%d")
            .build();

    private final ScheduledExecutorService scheduledExecutorService = Executors.newSingleThreadScheduledExecutor(
            threadFactory);

    @Autowired
    private BmpAsnInfoDao bmpAsnInfoDao;

    @Autowired
    private BmpRibStore ribStore;

    @Autowired
    private SessionUtils sessionUtils;

    private Integer hourOfTheDay = DEFAULT_HOUR_OF_THE_DAY;

    private boolean enabled = false;

    public void init() {
        if (!enabled) {
            // The names come from WHOIS queries to the registries, which not every installation may send
            LOG.info("The lookup of AS names is not enabled.");
            return;
        }
        Long hourOfTheDayInMinutes = Utils.getHourOfTheDayInMinutes(hourOfTheDay);
        // An exception escaping the task would cancel the schedule for good
        scheduledExecutorService.scheduleAtFixedRate(() -> {
            try {
                updateAsnInfo();
            } catch (Throwable t) {
                LOG.error("AS info update failed; will retry at the next scheduled interval", t);
            }
        }, hourOfTheDayInMinutes, TimeUnit.DAYS.toMinutes(1), TimeUnit.MINUTES);
    }

    public void destroy() {
        scheduledExecutorService.shutdownNow();
    }


    private void updateAsnInfo() {
        LOG.debug("Updating AsnInfo ++");
        // Bounded: every AS number is a query to a registry
        final List<BigInteger> asnList = ribStore.findOriginAsnsWithoutInfo(MAX_LOOKUPS_PER_RUN).stream().map(BigInteger::valueOf).collect(Collectors.toList());
        LOG.debug("Fetched `{}` asn elements", asnList.size());
        saveOrUpdateInDB(asnList);
        LOG.debug("Updating AsnInfo --");
    }

    private void saveOrUpdateInDB(List<BigInteger> asnList) {
        Set<BigInteger> batchedAsns = new HashSet<>();
        for (int i = 0; i < asnList.size(); i++) {
            batchedAsns.add(asnList.get(i));
            if ((i % 100 == 0 && i != 0) || i == asnList.size() - 1) {
                Set<BmpAsnInfo> bmpAsnInfos = fetchAsnInfoForBatch(batchedAsns);
                saveOrUpdateInSession(bmpAsnInfos);
                batchedAsns = new HashSet<>();
            }
        }

    }

    private BmpAsnInfo fetchAndBuildAsnInfo(BigInteger asn) {
        Optional<AsnInfo> asnInfoOptional = BmpWhoIsClient.getAsnInfo(asn.longValue());
        if (asnInfoOptional.isPresent()) {
            BmpAsnInfo bmpAsnInfo = new BmpAsnInfo();
            AsnInfo asnInfo = asnInfoOptional.get();
            bmpAsnInfo.setAsn(asnInfo.getAsn());
            bmpAsnInfo.setOrgId(asnInfo.getOrgId());
            bmpAsnInfo.setAsName(asnInfo.getAsName());
            bmpAsnInfo.setOrgName(asnInfo.getOrgName());
            bmpAsnInfo.setAddress(asnInfo.getAddress());
            bmpAsnInfo.setCity(asnInfo.getCity());
            bmpAsnInfo.setStateProv(asnInfo.getStateProv());
            bmpAsnInfo.setPostalCode(asnInfo.getPostalCode());
            bmpAsnInfo.setCountry(asnInfo.getCountry());
            bmpAsnInfo.setSource(asnInfo.getSource());
            bmpAsnInfo.setRawOutput(asnInfo.getRawOutput());
            bmpAsnInfo.setLastUpdated(Date.from(Instant.now()));
            return bmpAsnInfo;
        }
        return null;
    }

    private Set<BmpAsnInfo> fetchAsnInfoForBatch(Set<BigInteger> asnSet) {
        Set<BmpAsnInfo> bmpAsnInfos = new HashSet<>();
        asnSet.forEach(asn -> {
            BmpAsnInfo bmpAsnInfo = fetchAndBuildAsnInfo(asn);
            if (bmpAsnInfo != null) {
                bmpAsnInfos.add(bmpAsnInfo);
            }
        });
        return bmpAsnInfos;
    }

    private void saveOrUpdateInSession(Set<BmpAsnInfo> bmpAsnInfos) {
        sessionUtils.withTransaction(() -> {
            bmpAsnInfos.forEach(this::saveOrUpdateAsnInfo);
        });
    }

    private void saveOrUpdateAsnInfo(BmpAsnInfo bmpAsnInfo) {
        if (bmpAsnInfo != null) {
            try {
                bmpAsnInfoDao.saveOrUpdate(bmpAsnInfo);
            } catch (Exception e) {
                LOG.error("Exception while persisting BMP ASN Info  {}", bmpAsnInfo, e);
            }
        }
    }


    public void setBmpAsnInfoDao(BmpAsnInfoDao bmpAsnInfoDao) {
        this.bmpAsnInfoDao = bmpAsnInfoDao;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void setRibStore(BmpRibStore ribStore) {
        this.ribStore = ribStore;
    }

    public void setSessionUtils(SessionUtils sessionUtils) {
        this.sessionUtils = sessionUtils;
    }

    public void setHourOfTheDay(Integer hourOfTheDay) {
        this.hourOfTheDay = hourOfTheDay;
    }
}
