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
package org.opennms.web.rest.v2.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.apache.cxf.jaxrs.ext.multipart.Multipart;

import javax.ws.rs.Consumes;
import javax.ws.rs.DELETE;
import javax.ws.rs.DefaultValue;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.util.List;

@Path("mibs")
@Tag(name = "Mibs", description = "MIB Compiler API")
public interface MibRestApi {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "List MIB files",
            description = "List the MIB files in the pending and compiled directories.",
            operationId = "listMibFiles"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "MIB files retrieved successfully", content = @Content)
    })
    Response listMibFiles();

    @POST
    @Path("/upload")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Upload MIB files",
            description = "Upload one or more MIB files into the pending directory. "
                    + "Files whose name already exists in the pending or compiled directory are rejected per file.",
            operationId = "uploadMibFiles"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Per-file success/error report; at least one file was stored", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid request, or no file was stored (the body carries the per-file report)", content = @Content)
    })
    Response uploadMibFiles(@Multipart("upload") List<Attachment> attachments);

    @GET
    @Path("/{dir}/{name}")
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(
            summary = "Get MIB file content",
            description = "Return the raw text content of a pending or compiled MIB file.",
            operationId = "getMibFileContent"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Raw MIB content", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid directory or file name", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content)
    })
    Response getMibFileContent(@PathParam("dir") String dir, @PathParam("name") String name);

    @PUT
    @Path("/pending/{name}")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Update a pending MIB file",
            description = "Replace the raw text content of a pending MIB file. Compiled MIB files are read-only.",
            operationId = "updatePendingMibFile"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "File updated", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid file name or content too large", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content)
    })
    Response updatePendingMibFile(@PathParam("name") String name, String content);

    @DELETE
    @Path("/{dir}/{name}")
    @Operation(
            summary = "Delete a MIB file",
            description = "Delete a pending or compiled MIB file.",
            operationId = "deleteMibFile"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "File deleted", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid directory or file name", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content)
    })
    Response deleteMibFile(@PathParam("dir") String dir, @PathParam("name") String name);

    @POST
    @Path("/pending/{name}/compile")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Compile a pending MIB file",
            description = "Parse the pending MIB against the compiled MIB directory. On success the file is moved "
                    + "to the compiled directory as <MibName>.mib. On parse failure the response carries the "
                    + "formatted errors and any missing dependencies.",
            operationId = "compileMibFile"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Compilation result (success or parse errors)", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "A compiled MIB with the same name exists and overwrite=false", content = @Content)
    })
    Response compileMibFile(@PathParam("name") String name,
                            @QueryParam("overwrite") @DefaultValue("false") boolean overwrite);

    @POST
    @Path("/compiled/{name}/events")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Generate event definitions from a compiled MIB",
            description = "Parse the compiled MIB and generate event definitions for its notifications/traps. "
                    + "Returns the generated events document as XML for review; nothing is persisted. "
                    + "Persist the (possibly edited) XML via POST /eventconf/upload. "
                    + "conflicts lists, for each generated UEI, the definitions of other event sources that "
                    + "conflict with it; see POST /mibs/events/conflicts.",
            operationId = "generateMibEvents"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Generated events (or parse errors)", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content)
    })
    Response generateEvents(@PathParam("name") String name, @QueryParam("ueiBase") String ueiBase);

    @POST
    @Path("/events/conflicts")
    @Consumes({MediaType.APPLICATION_XML, MediaType.TEXT_XML, MediaType.TEXT_PLAIN})
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Find definitions of other event sources that conflict with events",
            description = "Check an events XML document, typically the edited one right before it is saved, "
                    + "against the event configuration. Returns the same map as conflicts in the "
                    + "generate-events response: each UEI of the document mapped to the conflicting definitions of "
                    + "other sources, each with its source name, an enabled flag (the source has an enabled "
                    + "definition of that UEI in the database), its UEI, a partial flag and its priority (0 for "
                    + "none). First come the sources that define the same UEI, compared without surrounding "
                    + "whitespace; disabled definitions count. Then come the enabled definitions that match the "
                    + "same traps under another UEI: the trap built from the enterprise ID, generic type and "
                    + "specific type of each definition is matched as OpenNMS matches a received trap, first "
                    + "against the definitions with a priority, then source by source in evaluation order, up to "
                    + "the first definition that matches the whole trap. The trap matches come from the loaded "
                    + "configuration, and those that the database no longer has enabled are dropped. A partial "
                    + "definition also requires varbinds, a host or a community, for example, so it matches only "
                    + "some instances of the trap; a source is partial for a UEI only if all its definitions of "
                    + "that UEI are. The source the events are saved as (the source query parameter, for example "
                    + "IF-MIB.events), the catch-all source, and vendor fallbacks (an enterprise ID pattern with "
                    + "no specific type or trap OID) that the new definitions are tried before are left out. The "
                    + "compiled MIB is not needed. "
                    + "At most 10 MB and 10000 distinct UEIs per request.",
            operationId = "findMibEventConflicts"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Conflicting definitions of other event sources, by UEI",
                    content = @Content),
            @ApiResponse(responseCode = "400", description = "Missing source or events XML, an oversized or invalid events XML, or too many UEIs", content = @Content)
    })
    Response findEventConflicts(@QueryParam("source") String source, String eventsXml);

    @POST
    @Path("/compiled/{name}/datacollection")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Generate a data collection group from a compiled MIB",
            description = "Parse the compiled MIB and generate a data collection group for its variables. "
                    + "Returns the generated datacollection-group as XML for review; nothing is persisted. "
                    + "Persist the (possibly edited) XML via POST /datacollectionconf/upload.",
            operationId = "generateMibDataCollection"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Generated data collection group (or parse errors)", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content)
    })
    Response generateDataCollection(@PathParam("name") String name);

    @POST
    @Path("/compiled/{name}/graph-templates")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
            summary = "Generate graph templates from a compiled MIB",
            description = "Parse the compiled MIB and generate prefab graph templates. With dryRun=true (default) "
                    + "the generated content is only returned for review; with dryRun=false it is also written to "
                    + "etc/snmp-graph.properties.d/<MibName>-graph.properties. An existing template file is only "
                    + "replaced with overwrite=true.",
            operationId = "generateMibGraphTemplates"
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Generated graph templates (or parse errors)", content = @Content),
            @ApiResponse(responseCode = "404", description = "File not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "The graph template file exists and overwrite=false", content = @Content)
    })
    Response generateGraphTemplates(@PathParam("name") String name,
                                    @QueryParam("dryRun") @DefaultValue("true") boolean dryRun,
                                    @QueryParam("overwrite") @DefaultValue("false") boolean overwrite);
}
